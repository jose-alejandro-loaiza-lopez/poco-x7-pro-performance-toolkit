#!/system/bin/sh
# rodin.sh - Motor embebido de Rodin Control para POCO X7 Pro (rodin / MT6899 / Mali-G720 MC7).
# Se ejecuta como root. Todo es runtime/data: no toca boot, kernel, DT ni AVB.
# Basado en gpu-core, cpu-profile.sh, force120-daemon y game-monitor.sh de rodin-gpu-cpu-tools.

set -u

STATE_DIR=/data/local/tmp/rodin-control
SELF=$(readlink -f "$0" 2>/dev/null || echo "$0")
[ -n "$SELF" ] || SELF="$0"

POL="0 4 7"
BASE=/sys/devices/system/cpu/cpufreq
CPU_LIMITS=/sys/class/thermal/thermal_message/cpu_limits
STOCK_GOV=sugov_ext
PERF_GOV=schedutil
THERMAL_SVC=mi_thermald

GPU_TBL=/proc/gpufreqv2/gpu_working_opp_table
GPU_C=/sys/class/thermal/cooling_device3/cur_state
GPU_D=/sys/class/devfreq/13000000.mali
GPU_F=/proc/gpufreqv2/fix_target_opp_index
GPU_P=/proc/gpufreqv2/gpufreq_status
GPU_LIMIT_TABLE=/proc/gpufreqv2/limit_table
GPU_UTIL=/sys/kernel/ged/hal/gpu_utilization

BATT_STATUS=/sys/class/power_supply/battery/status
BATT_CAP=/sys/class/power_supply/battery/capacity
CHG_ONLINE="/sys/class/power_supply/usb/online /sys/class/power_supply/ac/online /sys/class/power_supply/wireless/online"

WATCH_PID=$STATE_DIR/watch.pid
WATCH_LOG=$STATE_DIR/watch.log
WATCH_LAST=$STATE_DIR/watch.last
WATCH_POLL=5

GUARD_PID=$STATE_DIR/guard.pid
GUARD_LOG=$STATE_DIR/guard.log
GUARD_LAST=$STATE_DIR/guard.last
GUARD_LIMIT_FILE=$STATE_DIR/guard.limit
GUARD_POLL=3

F120_PID=$STATE_DIR/force120.pid
F120_LOG=$STATE_DIR/force120.log
F120_HZ=$STATE_DIR/force120.hz
F120_W=1220
F120_H=2712
F120_R=120

isnum() { case "${1:-}" in ''|*[!0-9]*) return 1;; *) return 0;; esac; }
negisnum() { case "${1:-}" in ''|-) return 1;; -*) case "${1#-}" in *[!0-9]*) return 1;; esac;; *[!0-9]*) return 1;; esac; return 0; }

fail() { echo "error=$1"; exit 1; }

ensure_root() {
  [ "$(id -u 2>/dev/null)" = "0" ] || fail not_root
}

ensure_state_dir() { mkdir -p "$STATE_DIR" 2>/dev/null; }

log_msg() { # file message
  echo "$(date '+%Y-%m-%d %H:%M:%S' 2>/dev/null) $2" >> "$1" 2>/dev/null
}

# ---------------------------------------------------------------- CPU helpers
hwmax() { cat "$BASE/policy$1/cpuinfo_max_freq" 2>/dev/null; }
hwmin() { cat "$BASE/policy$1/cpuinfo_min_freq" 2>/dev/null; }
get_govs() { cat "$BASE/policy0/scaling_available_governors" 2>/dev/null; }

gov_available() {
  case " $(get_govs) " in
    *" $1 "*) return 0;;
  esac
  return 1
}

set_gov() { for p in $POL; do echo "$1" > "$BASE/policy$p/scaling_governor" 2>/dev/null; done; }
set_min_hw() {
  for p in $POL; do
    m=$(hwmin "$p")
    [ -n "$m" ] && echo "$m" > "$BASE/policy$p/scaling_min_freq" 2>/dev/null
  done
}
set_max_hw() {
  for p in $POL; do
    m=$(hwmax "$p")
    [ -n "$m" ] && echo "$m" > "$BASE/policy$p/scaling_max_freq" 2>/dev/null
  done
}
set_cpu_limits_max() {
  [ -e "$CPU_LIMITS" ] || return 0
  for i in 0 1 2 3 4 5 6 7; do
    m=$(cat "/sys/devices/system/cpu/cpu$i/cpufreq/cpuinfo_max_freq" 2>/dev/null)
    [ -n "$m" ] && [ "$m" -gt 0 ] && echo "cpu$i $m" > "$CPU_LIMITS" 2>/dev/null
  done
}

svc_state() {
  s=$(getprop "init.svc.$THERMAL_SVC" 2>/dev/null)
  [ -n "$s" ] || s=unknown
  echo "$s"
}

thermal_start() {
  start "$THERMAL_SVC" 2>/dev/null || setprop ctl.start "$THERMAL_SVC"
  for _i in 1 2 3 4 5; do
    [ "$(getprop init.svc.$THERMAL_SVC)" = running ] && return 0
    sleep 0.2
  done
  return 1
}

thermal_stop() {
  stop "$THERMAL_SVC" 2>/dev/null || setprop ctl.stop "$THERMAL_SVC"
  for _i in 1 2 3 4 5; do
    [ "$(getprop init.svc.$THERMAL_SVC)" = stopped ] && return 0
    sleep 0.2
  done
  return 1
}

# Resolve and clamp a profile range against real hardware limits.
# A value of 0 (or empty) means hardware min/max.
resolve_min() { # value policy
  _v=$1; _p=$2; _lo=$(hwmin "$_p"); _hi=$(hwmax "$_p")
  isnum "$_lo" || _lo=0; isnum "$_hi" || _hi=0
  [ -n "$_v" ] && isnum "$_v" || _v=0
  [ "$_v" -le 0 ] && { echo "$_lo"; return; }
  [ "$_v" -lt "$_lo" ] && _v=$_lo
  [ "$_hi" -gt 0 ] && [ "$_v" -gt "$_hi" ] && _v=$_hi
  echo "$_v"
}
resolve_max() { # value policy
  _v=$1; _p=$2; _lo=$(hwmin "$_p"); _hi=$(hwmax "$_p")
  isnum "$_lo" || _lo=0; isnum "$_hi" || _hi=0
  [ -n "$_v" ] && isnum "$_v" || _v=0
  [ "$_v" -le 0 ] && { echo "$_hi"; return; }
  [ "$_v" -lt "$_lo" ] && _v=$_lo
  [ "$_hi" -gt 0 ] && [ "$_v" -gt "$_hi" ] && _v=$_hi
  echo "$_v"
}

apply_policy_range() { # policy min max
  _p=$1; _nmin=$2; _nmax=$3
  _d=$BASE/policy$_p
  _lo=$(hwmin "$_p"); isnum "$_lo" || _lo=0
  _rmin=$(resolve_min "$_nmin" "$_p")
  _rmax=$(resolve_max "$_nmax" "$_p")
  isnum "$_rmin" || _rmin=$_lo
  isnum "$_rmax" || _rmax=$_rmin
  [ "$_rmin" -gt "$_rmax" ] && _rmin=$_rmax
  # lower the floor first so a higher new max is always writable
  [ "$_lo" -gt 0 ] && echo "$_lo" > "$_d/scaling_min_freq" 2>/dev/null
  [ "$_rmax" -gt 0 ] && echo "$_rmax" > "$_d/scaling_max_freq" 2>/dev/null
  [ "$_rmin" -gt 0 ] && echo "$_rmin" > "$_d/scaling_min_freq" 2>/dev/null
}

cpu_apply() { # gov min0 max0 min4 max4 min7 max7 release_qos
  _gov=$1
  gov_available "$_gov" || fail invalid_governor
  set_min_hw
  apply_policy_range 0 "$2" "$3"
  apply_policy_range 4 "$4" "$5"
  apply_policy_range 7 "$6" "$7"
  set_gov "$_gov"
  [ "${8:-0}" = "1" ] && set_cpu_limits_max
  return 0
}

cpu_stock() {
  set_min_hw
  set_max_hw
  set_gov "$STOCK_GOV"
}

# ---------------------------------------------------------------- GPU helpers
opp_freq() { # idx -> kHz
  awk -v i="$(printf '%02d' "$1")" '$1=="[" i "]" { gsub(",", "", $3); print $3; exit }' "$GPU_TBL" 2>/dev/null
}
opp_mhz_index() { # mhz -> exact idx
  awk -v m="$1" '{ gsub(/[\[\]]/, "", $1); gsub(",", "", $3); if ($3/1000 == m+0) { print $1+0; exit } }' "$GPU_TBL" 2>/dev/null
}
opp_nearest() { # mhz -> "idx mhz"
  awk -v m="$1" '{
    gsub(/[\[\]]/, "", $1); gsub(",", "", $3);
    f=$3/1000; d=f-m; if (d<0) d=-d;
    if (NR==1 || d<bd) { bd=d; bi=$1; bf=f }
  } END { if (NR>0) print bi+0, bf+0 }' "$GPU_TBL" 2>/dev/null
}
opp_exists() { [ -n "$(opp_freq "$1")" ]; }

ppm_ceiling() {
  sed -n '/PPM Ceiling/s/.*LimitIndex: *\([0-9-]*\).*/\1/p' "$GPU_P" 2>/dev/null | head -1
}
gpu_real_freq() {
  grep -m1 '^\[GPU   REALOPP\]' "$GPU_P" 2>/dev/null | sed 's/.*OutFreq: *\([0-9]*\).*/\1/'
}

reset_gpu_nodes() {
  echo "-1 -1" > "$GPU_F" 2>/dev/null
  echo 21 > "$GPU_C" 2>/dev/null
  echo dummy > "$GPU_D/governor" 2>/dev/null
  echo 754000000 > "$GPU_D/max_freq" 2>/dev/null
}

# ------------------------------------------------------- POWERHAL GPU limiter
# MediaTek/Xiaomi power_app_cfg.xml applies per-app POWERHAL perf locks (e.g.
# Genshin Impact caps the GPU at OPP 21 = 754 MHz via limiter id 12/POWERHAL).
# The kernel debug node lets us disable just that limiter for every app/game:
#   switch 12 0 1 -> POWERHAL ceiling disabled (c_enable=0)
#   switch 12 1 1 -> POWERHAL ceiling restored (factory state)
# Kernel/HAL thermal limiters (THERMAL_AP, PEAK_POWER, etc.) stay active.
powerhal_bypass_enable() {
  [ -w "$GPU_LIMIT_TABLE" ] || fail powerhal_unavailable
  echo "switch 12 0 1" > "$GPU_LIMIT_TABLE" 2>/dev/null || fail powerhal_unavailable
}

powerhal_restore() {
  if [ -w "$GPU_LIMIT_TABLE" ]; then
    echo "switch 12 1 1" > "$GPU_LIMIT_TABLE" 2>/dev/null || true
  fi
}

apply_gpu_opp() { # idx
  _idx=$(( $1 + 0 ))
  [ "$_idx" -ge 0 ] && [ "$_idx" -le 40 ] || fail invalid_opp_index
  _khz=$(opp_freq "$_idx")
  [ -n "$_khz" ] || fail invalid_opp_index

  # mi_thermald reimposes 754 MHz by fixed policy; stop it before pinning an OPP.
  thermal_stop

  # The three writes MUST stay back-to-back: if the thermal HAL processes
  # cooling=0 before max_freq it injects THERMAL_AP=40 and blocks the raise.
  echo 0 > "$GPU_C" 2>/dev/null
  echo "$((_khz * 1000))" > "$GPU_D/max_freq" 2>/dev/null
  echo "$_idx $_idx" > "$GPU_F" 2>/dev/null
  sleep 1

  _got=$(ppm_ceiling)
  if [ "$_got" != "$_idx" ]; then
    reset_gpu_nodes
    sleep 6
    thermal_stop
    echo 0 > "$GPU_C" 2>/dev/null
    echo "$((_khz * 1000))" > "$GPU_D/max_freq" 2>/dev/null
    echo "$_idx $_idx" > "$GPU_F" 2>/dev/null
    sleep 1
    _got=$(ppm_ceiling)
  fi

  echo "gpu_applied=$_idx"
  echo "gpu_mhz=$((_khz / 1000))"
  echo "gpu_khz=$_khz"
  echo "gpu_ceiling=$_got"
  [ "$_got" != "$_idx" ] && echo "gpu_warn=1"
  return 0
}

# ---------------------------------------------------------------- Daemon utils
daemon_alive() { # pidfile marker -> echoes pid
  [ -s "$1" ] || return 1
  _p=$(cat "$1" 2>/dev/null)
  isnum "$_p" || return 1
  [ -d "/proc/$_p" ] || return 1
  if [ -n "${2:-}" ]; then
    _cmd=$(tr '\0' ' ' < "/proc/$_p/cmdline" 2>/dev/null)
    case "$_cmd" in
      *"$2"*) echo "$_p"; return 0;;
      *) return 1;;
    esac
  fi
  echo "$_p"
  return 0
}

pid_file_alive() {
  [ -s "$1" ] || return 1
  _p=$(cat "$1" 2>/dev/null)
  isnum "$_p" || return 1
  [ -d "/proc/$_p" ] || return 1
  return 0
}

stop_pidfile_daemon() { # pidfile marker
  if _p=$(daemon_alive "$1" "${2:-}"); then
    kill "$_p" 2>/dev/null
    for _i in 1 2 3 4 5; do
      [ -d "/proc/$_p" ] || break
      sleep 0.2
    done
    [ -d "/proc/$_p" ] && kill -9 "$_p" 2>/dev/null
  fi
  rm -f "$1" 2>/dev/null
}

spawn_daemon() { # out_log args...
  _log=$1; shift
  : > "$_log" 2>/dev/null
  if command -v setsid >/dev/null 2>&1; then
    nohup setsid sh "$SELF" "$@" </dev/null >>"$_log" 2>&1 &
  else
    nohup sh "$SELF" "$@" </dev/null >>"$_log" 2>&1 &
  fi
}

wait_pidfile() { # pidfile marker
  for _i in 1 2 3 4 5 6 7 8 9 10; do
    daemon_alive "$1" "${2:-}" >/dev/null && return 0
    sleep 0.2
  done
  return 1
}

# ---------------------------------------------------------------- Charger / battery
charger_connected() {
  s=$(cat "$BATT_STATUS" 2>/dev/null)
  case "$s" in Charging|Full) return 0;; esac
  for n in $CHG_ONLINE; do
    v=$(cat "$n" 2>/dev/null)
    [ -n "$v" ] && [ "$v" != "0" ] && return 0
  done
  return 1
}

# ---------------------------------------------------------------- Temperatures
# Sets T_GPU, T_BIG, T_MED, T_LIT, T_SOC, T_BATT, T_AP in milli-Celsius (-1 when absent).
# On some rodin firmware gpu0/1/2 report -274000 (sensor disabled); in that case
# temp.gpu falls back to mtktsAP so the dashboard still shows a valid reading.
read_temps() {
  T_GPU=-1; T_BIG=-1; T_MED=-1; T_LIT=-1; T_SOC=-1; T_BATT=-1; T_AP=-1
  for z in /sys/class/thermal/thermal_zone*; do
    [ -r "$z/type" ] || continue
    read -r zt < "$z/type" 2>/dev/null || continue
    [ -r "$z/temp" ] || continue
    read -r zv < "$z/temp" 2>/dev/null || continue
    negisnum "$zv" || continue
    # ignore disabled sensors (-274 C) when maxing out
    [ "$zv" -lt -40000 ] && continue
    case "$zt" in
      gpu0|gpu1|gpu2|gpu3|gpu-*|gpu_*|*gpu*|*GPU*|*Gpu*)
        [ "$zv" -gt "$T_GPU" ] && T_GPU=$zv;;
      cpu-big*|cpu_big*|big0|big1|big2)
        [ "$zv" -gt "$T_BIG" ] && T_BIG=$zv;;
      cpu-medium*|cpu_medium*|cpu-mid*|medium0|medium1|medium2)
        [ "$zv" -gt "$T_MED" ] && T_MED=$zv;;
      cpu-little*|cpu_little*|little0|little1|little2)
        [ "$zv" -gt "$T_LIT" ] && T_LIT=$zv;;
      soc_max|soc-top*|soc-bot*|soc*)
        [ "$zv" -gt "$T_SOC" ] && T_SOC=$zv;;
      battery|batt*)
        [ "$zv" -gt "$T_BATT" ] && T_BATT=$zv;;
      mtktsAP)
        [ "$zv" -gt "$T_AP" ] && T_AP=$zv;;
    esac
  done
  if [ "$T_GPU" -lt 0 ] && [ "$T_AP" -gt 0 ]; then
    T_GPU=$T_AP
  fi
  T_CORE=-1
  for _tv in "$T_GPU" "$T_BIG" "$T_MED" "$T_LIT" "$T_SOC"; do
    [ "$_tv" -gt "$T_CORE" ] && T_CORE=$_tv
  done
}

to_c() { # milliC -> integer C, -1 if absent
  if [ "$1" -lt 0 ]; then echo -1; else echo $(( $1 / 1000 )); fi
}

# ---------------------------------------------------------------- Charge watchdog
apply_stock_all() {
  cpu_stock
  reset_gpu_nodes
  thermal_start
}

watch_daemon() {
  ensure_root
  ensure_state_dir
  trap 'if [ "$(cat "$WATCH_PID" 2>/dev/null)" = "$$" ]; then rm -f "$WATCH_PID"; fi' EXIT
  trap 'exit 0' INT TERM
  echo $$ > "$WATCH_PID"
  log_msg "$WATCH_LOG" "=== watchdog de carga INICIO (pid $$) ==="
  while :; do
    if charger_connected; then
      log_msg "$WATCH_LOG" "cargador conectado: aplicando stock y reactivando $THERMAL_SVC"
      apply_stock_all
      stop_guard_daemon
      date '+%s' > "$WATCH_LAST" 2>/dev/null
      log_msg "$WATCH_LOG" "stock aplicado; el watchdog termina (carga rapida restaurada)"
      exit 0
    fi
    sleep "$WATCH_POLL"
  done
}

start_watch() {
  stop_watch
  spawn_daemon "$WATCH_LOG" __watch
  wait_pidfile "$WATCH_PID" __watch
  if [ $? -ne 0 ]; then
    echo "error=watch_start_failed"
    return 1
  fi
  return 0
}

stop_watch() { stop_pidfile_daemon "$WATCH_PID" __watch; }

# ---------------------------------------------------------------- Thermal guard
stop_guard_daemon() { stop_pidfile_daemon "$GUARD_PID" __guard; }

guard_daemon() { # limitC
  ensure_root
  ensure_state_dir
  _limit=$1
  isnum "$_limit" || _limit=72
  [ "$_limit" -lt 55 ] && _limit=55
  [ "$_limit" -gt 90 ] && _limit=90
  trap 'if [ "$(cat "$GUARD_PID" 2>/dev/null)" = "$$" ]; then rm -f "$GUARD_PID"; fi' EXIT
  trap 'exit 0' INT TERM
  echo $$ > "$GUARD_PID"
  log_msg "$GUARD_LOG" "=== guardia termica INICIO (pid $$, limite ${_limit}C) ==="
  while :; do
    read_temps
    _core=$(to_c "$T_CORE")
    if [ "$_core" -ge "$_limit" ]; then
      log_msg "$GUARD_LOG" "temperatura ${_core}C >= ${_limit}C: restaurando stock"
      apply_stock_all
      stop_watch
      date '+%s' > "$GUARD_LAST" 2>/dev/null
      log_msg "$GUARD_LOG" "stock aplicado; guardia termica termina"
      exit 0
    fi
    sleep "$GUARD_POLL"
  done
}

start_guard() { # limitC
  _limit=$1
  isnum "$_limit" || _limit=72
  [ "$_limit" -lt 55 ] && _limit=55
  [ "$_limit" -gt 90 ] && _limit=90
  stop_guard_daemon
  echo "$_limit" > "$GUARD_LIMIT_FILE" 2>/dev/null
  spawn_daemon "$GUARD_LOG" __guard "$_limit"
  wait_pidfile "$GUARD_PID" __guard
  if [ $? -ne 0 ]; then
    echo "error=guard_start_failed"
    return 1
  fi
  return 0
}

guard_apply() { # on limit
  if [ "$1" = "1" ]; then
    start_guard "${2:-72}"
  else
    stop_guard_daemon
    return 0
  fi
}

# ---------------------------------------------------------------- Force 120 Hz
f120_setting() { # namespace key value
  _cur=$(settings get "$1" "$2" 2>/dev/null)
  if [ "$_cur" != "$3" ]; then
    settings put "$1" "$2" "$3" >/dev/null 2>&1 && log_msg "$F120_LOG" "settings $1/$2: $_cur -> $3"
  fi
}
f120_resetprop() { # key value
  if [ -x /data/adb/ksu/bin/resetprop ]; then
    /data/adb/ksu/bin/resetprop "$1" "$2" 2>/dev/null
  elif command -v resetprop >/dev/null 2>&1; then
    resetprop "$1" "$2" 2>/dev/null
  fi
}
f120_apply_props() {
  f120_resetprop persist.sys.smartpower.display_camera_fps_enable false
  f120_resetprop ro.vendor.fps.switch.thermal false
  f120_resetprop ro.vendor.display.video_or_camera_fps.support false
}
f120_apply_settings() {
  f120_setting system thermal_limit_refresh_rate "$F120_R"
  f120_setting system min_refresh_rate "$F120_R"
  f120_setting system peak_refresh_rate "$F120_R"
  f120_setting secure user_refresh_rate "$F120_R"
  f120_setting secure miui_refresh_rate "$F120_R"
  f120_setting secure support_highfps 1
  f120_setting system is_smart_fps 0
}
f120_apply_display() {
  cmd display set-user-preferred-display-mode "$F120_W" "$F120_H" "$F120_R" >/dev/null 2>&1
  cmd display set-match-content-frame-rate-pref 0 >/dev/null 2>&1
}
f120_current_hz() {
  dumpsys SurfaceFlinger 2>/dev/null | grep -m1 'activeMode=' | sed -n 's/.*vsyncRate=\([0-9.]*\).*/\1/p'
}
f120_refresh_hz_file() {
  _hz=$(f120_current_hz)
  [ -n "$_hz" ] && echo "$_hz" > "$F120_HZ" 2>/dev/null
}

force120_daemon() {
  ensure_root
  ensure_state_dir
  trap 'if [ "$(cat "$F120_PID" 2>/dev/null)" = "$$" ]; then rm -f "$F120_PID"; fi' EXIT
  trap 'exit 0' INT TERM
  echo $$ > "$F120_PID"
  log_msg "$F120_LOG" "=== force120 INICIO (pid $$) ==="
  f120_apply_props
  f120_apply_settings
  f120_apply_display
  f120_refresh_hz_file
  _i=0
  while [ -f "$F120_PID" ] && [ "$(cat "$F120_PID" 2>/dev/null)" = "$$" ]; do
    f120_setting system thermal_limit_refresh_rate "$F120_R"
    f120_setting system min_refresh_rate "$F120_R"
    f120_setting system peak_refresh_rate "$F120_R"
    f120_setting secure user_refresh_rate "$F120_R"
    f120_setting secure miui_refresh_rate "$F120_R"
    _i=$((_i + 1))
    if [ $((_i % 10)) -eq 0 ]; then
      _hz=$(f120_current_hz)
      [ -n "$_hz" ] && echo "$_hz" > "$F120_HZ" 2>/dev/null
      case "$_hz" in
        120*|12[0-9]*) : ;;
        *)
          f120_apply_display
          log_msg "$F120_LOG" "SF en ${_hz:-?} Hz -> re-forzado 120 Hz"
          ;;
      esac
    fi
    sleep 2
  done
  log_msg "$F120_LOG" "=== force120 FIN (pid $$) ==="
}

force120_start() {
  if daemon_alive "$F120_PID" __force120 >/dev/null; then
    return 0
  fi
  rm -f "$F120_PID"
  spawn_daemon "$F120_LOG" __force120
  wait_pidfile "$F120_PID" __force120
  if [ $? -ne 0 ]; then
    echo "error=force120_start_failed"
    return 1
  fi
  return 0
}

force120_stop() {
  stop_pidfile_daemon "$F120_PID" __force120
  rm -f "$F120_HZ" 2>/dev/null
  return 0
}

force120_apply() { # 1|0
  if [ "$1" = "1" ]; then
    force120_start
  else
    force120_stop
  fi
}

# ---------------------------------------------------------------- Snapshot
print_snapshot() {
  echo "ok=1"
  echo "root=$(id -u 2>/dev/null)"
  echo "device=$(getprop ro.product.device 2>/dev/null | tr ' ' '_')"
  echo "sdk=$(getprop ro.build.version.sdk 2>/dev/null)"
  echo "mi_thermald=$(svc_state)"
  echo "govs=$(get_govs | tr ' ' ',' | sed 's/,*$//')"
  [ -r "$GPU_TBL" ] && echo "gpu.present=1" || echo "gpu.present=0"

  for p in $POL; do
    d=$BASE/policy$p
    echo "cpu.$p.cur=$(cat "$d/scaling_cur_freq" 2>/dev/null || echo 0)"
    echo "cpu.$p.min=$(cat "$d/scaling_min_freq" 2>/dev/null || echo 0)"
    echo "cpu.$p.max=$(cat "$d/scaling_max_freq" 2>/dev/null || echo 0)"
    echo "cpu.$p.hwmin=$(cat "$d/cpuinfo_min_freq" 2>/dev/null || echo 0)"
    echo "cpu.$p.hwmax=$(cat "$d/cpuinfo_max_freq" 2>/dev/null || echo 0)"
    echo "cpu.$p.gov=$(cat "$d/scaling_governor" 2>/dev/null || echo unknown)"
    echo "cpu.$p.freqs=$(cat "$d/scaling_available_frequencies" 2>/dev/null | sed 's/^ *//; s/ *$//' | tr ' ' ',')"
  done

  awk '
    $1 ~ /^cpu[0-9]+$/ {
      n = substr($1, 4) + 0
      t = 0; for (i = 2; i <= NF; i++) t += $i
      idle = $5 + $6
      if (n <= 3) { t0 += t; i0 += idle }
      else if (n <= 6) { t4 += t; i4 += idle }
      else if (n == 7) { t7 += t; i7 += idle }
    }
    END {
      printf "cpu.0.stat_total=%d\ncpu.0.stat_idle=%d\n", t0, i0
      printf "cpu.4.stat_total=%d\ncpu.4.stat_idle=%d\n", t4, i4
      printf "cpu.7.stat_total=%d\ncpu.7.stat_idle=%d\n", t7, i7
    }' /proc/stat 2>/dev/null

  # Kernel read formats seen on rodin:
  #   "[GPUFREQ-DEBUG] fix GPU/STACK OPP index is disabled"
  #   "[GPUFREQ-DEBUG] fix GPU/STACK OPP index: 21/21"
  #   "-1 -1" / "10 10" (older kernels)
  _fixraw=$(cat "$GPU_F" 2>/dev/null)
  _fix=$(echo "$_fixraw" | sed -n 's/.*index: *\([0-9-][0-9]*\) *\/ *\([0-9-][0-9]*\).*/\1,\2/p' | head -1)
  if [ -z "$_fix" ]; then
    case "$_fixraw" in
      *disabled*|"") _fix="-1,-1";;
      *) _fix=$(echo "$_fixraw" | tr ' ' ',' | tr -d '\n');;
    esac
  fi
  echo "gpu.fix=$_fix"
  echo "gpu.ceiling=$(ppm_ceiling)"
  # 1 = POWERHAL GPU limiter enabled (factory), 0 = evaded (switch 12 0 1), -1 = unknown
  _ph=$(awk '$2=="POWERHAL" { print $6; exit }' "$GPU_LIMIT_TABLE" 2>/dev/null)
  case "$_ph" in
    0) echo "gpu.powerhal=0";;
    1) echo "gpu.powerhal=1";;
    *) echo "gpu.powerhal=-1";;
  esac
  echo "gpu.cool=$(cat "$GPU_C" 2>/dev/null || echo -1)"
  _gmax=$(cat "$GPU_D/max_freq" 2>/dev/null || echo 0); isnum "$_gmax" || _gmax=0
  _gmin=$(cat "$GPU_D/min_freq" 2>/dev/null || echo 0); isnum "$_gmin" || _gmin=0
  _gcur=$(cat "$GPU_D/cur_freq" 2>/dev/null || echo 0); isnum "$_gcur" || _gcur=0
  echo "gpu.max=$((_gmax / 1000))"
  echo "gpu.min=$((_gmin / 1000))"
  echo "gpu.cur=$((_gcur / 1000))"
  echo "gpu.gov=$(cat "$GPU_D/governor" 2>/dev/null || echo unknown)"
  # GED reports "<opp_index> <freq_khz>" on rodin (e.g. "21 754000").
  _gedraw=$(cat /sys/kernel/ged/hal/current_freqency 2>/dev/null)
  _gedfreq=$(echo "$_gedraw" | awk '{print $NF}')
  isnum "$_gedfreq" || _gedfreq=0
  echo "gpu.ged=$_gedfreq"
  echo "gpu.real=$(gpu_real_freq)"
  echo "gpu.util=$(awk '{print $1}' "$GPU_UTIL" 2>/dev/null || echo 0)"

  _bs=$(cat "$BATT_STATUS" 2>/dev/null | tr ' ' '_')
  echo "batt.status=${_bs:-unknown}"
  echo "batt.cap=$(cat "$BATT_CAP" 2>/dev/null || echo -1)"
  charger_connected && echo "batt.charger=1" || echo "batt.charger=0"

  pid_file_alive "$WATCH_PID" && echo "watch.active=1" || echo "watch.active=0"
  echo "watch.last=$(cat "$WATCH_LAST" 2>/dev/null)"
  pid_file_alive "$GUARD_PID" && echo "guard.active=1" || echo "guard.active=0"
  echo "guard.limit=$(cat "$GUARD_LIMIT_FILE" 2>/dev/null || echo 72)"
  echo "guard.last=$(cat "$GUARD_LAST" 2>/dev/null)"
  pid_file_alive "$F120_PID" && echo "f120.active=1" || echo "f120.active=0"
  echo "f120.hz=$(cat "$F120_HZ" 2>/dev/null)"

  read_temps
  echo "temp.gpu=$(to_c "$T_GPU")"
  echo "temp.big=$(to_c "$T_BIG")"
  echo "temp.medium=$(to_c "$T_MED")"
  echo "temp.little=$(to_c "$T_LIT")"
  echo "temp.soc=$(to_c "$T_SOC")"
  echo "temp.battery=$(to_c "$T_BATT")"
  echo "temp.core=$(to_c "$T_CORE")"
}

print_opps() {
  [ -r "$GPU_TBL" ] || fail gpu_table_missing
  sed -n 's/^\[\([0-9][0-9]\)\] freq: *\([0-9]*\),.*/\1 \2/p' "$GPU_TBL" 2>/dev/null | while read -r i f; do
    i=${i#0}
    [ -n "$i" ] || i=0
    printf "opp=%d:%s\n" "$i" "$f"
  done
}

# ---------------------------------------------------------------- Commands
cmd_profile_apply() {
  # gov min0 max0 min4 max4 min7 max7 gpuMode oppIdx thermal releaseQos watch force120 guardOn guardLimit powerhalBypass
  [ $# -ge 16 ] || fail invalid_args
  _gov=$1; _m0=$2; _x0=$3; _m4=$4; _x4=$5; _m7=$6; _x7=$7
  _gpu_mode=$8; _opp=$9; _thermal=${10}; _release=${11}
  _watch=${12}; _f120=${13}; _gon=${14}; _glimit=${15}; _pbypass=${16}

  gov_available "$_gov" || fail invalid_governor
  case "$_gpu_mode" in
    stock) : ;;
    opp)
      isnum "$_opp" || fail invalid_opp_index
      [ "$_opp" -ge 0 ] && [ "$_opp" -le 40 ] || fail invalid_opp_index
      [ -r "$GPU_TBL" ] || fail gpu_table_missing
      opp_exists "$_opp" || fail invalid_opp_index
      ;;
    *) fail invalid_gpu_mode;;
  esac
  [ -r "$GPU_F" ] || fail gpu_not_writable
  case "$_pbypass" in 0|1) : ;; *) _pbypass=0;; esac
  if [ "$_pbypass" = "1" ]; then
    [ -w "$GPU_LIMIT_TABLE" ] || fail powerhal_unavailable
  fi

  ensure_state_dir
  stop_watch
  stop_guard_daemon

  cpu_apply "$_gov" "$_m0" "$_x0" "$_m4" "$_x4" "$_m7" "$_x7" "$_release"

  if [ "$_gpu_mode" = "opp" ]; then
    apply_gpu_opp "$_opp" || exit 1
    # mi_thermald would overwrite the fixed OPP with 754 MHz
    _thermal=stopped
  else
    reset_gpu_nodes
    echo "gpu_stock=1"
  fi

  if [ "$_pbypass" = "1" ]; then
    powerhal_bypass_enable
  else
    powerhal_restore
  fi
  echo "powerhal_bypass=$_pbypass"

  force120_apply "$_f120"

  if [ "$_thermal" = "stopped" ]; then
    thermal_stop
  else
    thermal_start
  fi
  echo "mi_thermald=$(svc_state)"

  [ "$_watch" = "1" ] && { start_watch || exit 1; echo "watch=1"; } || echo "watch=0"
  [ "$_gon" = "1" ] && { start_guard "$_glimit" || exit 1; echo "guard=1"; } || echo "guard=0"
  echo "applied=1"
}

cmd_cpu_manual() {
  # gov min0 max0 min4 max4 min7 max7 thermal releaseQos watch guardOn guardLimit
  [ $# -ge 12 ] || fail invalid_args
  _gov=$1; _m0=$2; _x0=$3; _m4=$4; _x4=$5; _m7=$6; _x7=$7
  _thermal=$8; _release=$9; _watch=${10}; _gon=${11}; _glimit=${12}
  gov_available "$_gov" || fail invalid_governor
  ensure_state_dir
  stop_watch
  cpu_apply "$_gov" "$_m0" "$_x0" "$_m4" "$_x4" "$_m7" "$_x7" "$_release"
  if [ "$_thermal" = "stopped" ]; then
    thermal_stop
  else
    thermal_start
  fi
  guard_apply "$_gon" "$_glimit"
  if [ "$_watch" = "1" ]; then
    start_watch || exit 1
  fi
  echo "mi_thermald=$(svc_state)"
  echo "applied=1"
}

cmd_gpu_opp() {
  # idx guardOn guardLimit
  [ $# -ge 3 ] || fail invalid_args
  [ -r "$GPU_TBL" ] || fail gpu_table_missing
  [ -r "$GPU_F" ] || fail gpu_not_writable
  ensure_state_dir
  apply_gpu_opp "$1" || exit 1
  guard_apply "$2" "$3"
  echo "mi_thermald=$(svc_state)"
  echo "applied=1"
}

cmd_gpu_stock() {
  ensure_state_dir
  reset_gpu_nodes
  powerhal_restore
  thermal_start
  echo "gpu_stock=1"
  echo "mi_thermald=$(svc_state)"
  echo "applied=1"
}

cmd_restore_all() {
  ensure_state_dir
  stop_watch
  stop_guard_daemon
  force120_stop
  cpu_stock
  reset_gpu_nodes
  powerhal_restore
  thermal_start
  echo "gpu_stock=1"
  echo "mi_thermald=$(svc_state)"
  echo "applied=1"
}

cmd_powerhal_bypass() {
  # 1/on  = disable POWERHAL GPU limiter for all apps/games (switch 12 0 1)
  # 0/off = restore factory POWERHAL GPU limiter (switch 12 1 1)
  case "${1:-}" in
    1|on|bypass)
      powerhal_bypass_enable
      echo "powerhal=0"
      ;;
    0|off|restore)
      [ -w "$GPU_LIMIT_TABLE" ] || fail powerhal_unavailable
      echo "switch 12 1 1" > "$GPU_LIMIT_TABLE" 2>/dev/null || fail powerhal_unavailable
      echo "powerhal=1"
      ;;
    *) fail invalid_args;;
  esac
}

cmd_force120() {
  ensure_state_dir
  case "${1:-start}" in
    start) force120_start || exit 1; echo "f120=1";;
    stop) force120_stop; echo "f120=0";;
    restart) force120_stop; force120_start || exit 1; echo "f120=1";;
    status) pid_file_alive "$F120_PID" && echo "f120=1" || echo "f120=0"; echo "f120.hz=$(cat "$F120_HZ" 2>/dev/null)";;
    *) fail invalid_args;;
  esac
}

cmd_guard_set() {
  # on|off limit
  ensure_state_dir
  _on=${1:-0}; _lim=${2:-72}
  if [ "$_on" = "1" ] || [ "$_on" = "on" ]; then
    start_guard "$_lim" || exit 1
    echo "guard=1"
  else
    stop_guard_daemon
    echo "guard=0"
  fi
}

cmd_watch_stop() {
  ensure_state_dir
  stop_watch
  echo "watch=0"
}

usage() {
  cat <<'EOF'
Uso: rodin.sh <comando>
  snapshot
  opps
  profile-apply <gov> <min0> <max0> <min4> <max4> <min7> <max7> <gpuMode> <oppIdx> <thermal> <releaseQos> <watch> <force120> <guardOn> <guardLimit> <powerhalBypass>
  cpu-manual <gov> <min0> <max0> <min4> <max4> <min7> <max7> <thermal> <releaseQos> <watch> <guardOn> <guardLimit>
  gpu-opp <idx> <guardOn> <guardLimit>
  gpu-stock
  restore-all
  watch-stop
  guard-set <0|1> <limitC>
  powerhal-bypass <0|1>
  force120 <start|stop|restart|status>
EOF
}

cmd="${1:-usage}"
[ $# -gt 0 ] && shift

case "$cmd" in
  usage|help|-h|--help) usage; exit 0;;
esac

if [ "$(id -u 2>/dev/null)" != "0" ]; then
  echo "ok=0"
  echo "error=not_root"
  exit 1
fi
ensure_state_dir

case "$cmd" in
  snapshot) print_snapshot;;
  opps) print_opps;;
  profile-apply) cmd_profile_apply "$@";;
  cpu-manual) cmd_cpu_manual "$@";;
  gpu-opp) cmd_gpu_opp "$@";;
  gpu-stock) cmd_gpu_stock;;
  restore-all) cmd_restore_all;;
  watch-stop) cmd_watch_stop;;
  guard-set) cmd_guard_set "$@";;
  powerhal-bypass) cmd_powerhal_bypass "$@";;
  force120) cmd_force120 "$@";;
  __watch) watch_daemon;;
  __guard) guard_daemon "${1:-72}";;
  __force120) force120_daemon;;
  *) fail unknown_command;;
esac
