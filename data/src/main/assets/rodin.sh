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
CPU_POWERHAL_FREQ=/proc/powerhal_cpu_ctrl/perfserv_freq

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

CPU_BYPASS_PID=$STATE_DIR/cpu_bypass.pid
CPU_BYPASS_LOG=$STATE_DIR/cpu_bypass.log
CPU_BYPASS_LAST=$STATE_DIR/cpu_bypass.last
CPU_BYPASS_PKG=$STATE_DIR/cpu_bypass.pkg

REFRESH_PID=$STATE_DIR/refresh.pid
REFRESH_LOG=$STATE_DIR/refresh.log
REFRESH_HZ=$STATE_DIR/refresh.hz
REFRESH_TARGET=$STATE_DIR/refresh.target
REFRESH_W=1220
REFRESH_H=2712
LEGACY_F120_PID=$STATE_DIR/force120.pid
LEGACY_F120_HZ=$STATE_DIR/force120.hz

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

# -------------------------------------------------------- POWERHAL CPU limiter
# Hardware per-app profiles in power_app_cfg.xml also cap CPU clusters via
# PERF_RES_CPUFREQ_MAX_CLUSTER_* (e.g. Genshin Impact 1500/2600/2600 MHz).
# The MTK kernel module exposes those user limits at
# /proc/powerhal_cpu_ctrl/perfserv_freq. Its write format is a single
# "<cpuIndex> <minKHz> <maxKHz>" triple per cluster (0=little, 4=medium, 7=big);
# flat min/max lists are silently ignored by the driver. POWERHAL re-applies its
# caps periodically while a game is foreground, so a small daemon keeps them at
# the hardware maxima. The user's own scaling_min/max_freq limits still apply.
cpu_powerhal_available() { [ -r "$CPU_POWERHAL_FREQ" ] && [ -w "$CPU_POWERHAL_FREQ" ]; }

foreground_package() {
  dumpsys activity activities 2>/dev/null | sed -n 's/.*topResumedActivity=.* u[0-9][0-9]* \([^ /)]*\).*/\1/p' | head -1
}

cpu_powerhal_write() { # cpuIndex minKHz maxKHz
  case "${1:-}" in 0|4|7) : ;; *) return 1;; esac
  printf '%s %s %s' "$1" "$2" "$3" > "$CPU_POWERHAL_FREQ" 2>/dev/null || return 1
  return 0
}

cpu_powerhal_sync_once() {
  [ -r "$CPU_POWERHAL_FREQ" ] || return 0
  _cur=$(awk '{print $1, $2, $9, $10, $15, $16}' "$CPU_POWERHAL_FREQ" 2>/dev/null)
  [ -n "$_cur" ] || return 0
  # shellcheck disable=SC2086
  set -- $_cur
  [ $# -ge 6 ] || return 0
  _cm0=$1; _cx0=$2; _cm4=$3; _cx4=$4; _cm7=$5; _cx7=$6
  _lo0=$(hwmin 0); _hi0=$(hwmax 0)
  _lo4=$(hwmin 4); _hi4=$(hwmax 4)
  _lo7=$(hwmin 7); _hi7=$(hwmax 7)
  isnum "$_lo0" || _lo0=0; isnum "$_hi0" || _hi0=0
  isnum "$_lo4" || _lo4=0; isnum "$_hi4" || _hi4=0
  isnum "$_lo7" || _lo7=0; isnum "$_hi7" || _hi7=0
  # Remember the lowest cap seen per cluster while bypass is active so a
  # temporary partial re-apply by POWERHAL does not lose the full app profile.
  _sm0=$_lo0; _sx0=$_hi0; _sm4=$_lo4; _sx4=$_hi4; _sm7=$_lo7; _sx7=$_hi7
  if [ -s "$CPU_BYPASS_LAST" ]; then
    while read -r _i _mn _mx; do
      case "${_i:-}" in
        0) isnum "$_mx" && _sx0=$_mx; isnum "$_mn" && _sm0=$_mn;;
        4) isnum "$_mx" && _sx4=$_mx; isnum "$_mn" && _sm4=$_mn;;
        7) isnum "$_mx" && _sx7=$_mx; isnum "$_mn" && _sm7=$_mn;;
      esac
    done < "$CPU_BYPASS_LAST"
  fi
  _capped=0
  if isnum "$_cx0" && [ "$_hi0" -gt 0 ] && [ "$_cx0" -lt "$_hi0" ]; then
    _capped=1
    [ "$_cx0" -lt "$_sx0" ] && { _sx0=$_cx0; _sm0=$_cm0; }
  fi
  if isnum "$_cx4" && [ "$_hi4" -gt 0 ] && [ "$_cx4" -lt "$_hi4" ]; then
    _capped=1
    [ "$_cx4" -lt "$_sx4" ] && { _sx4=$_cx4; _sm4=$_cm4; }
  fi
  if isnum "$_cx7" && [ "$_hi7" -gt 0 ] && [ "$_cx7" -lt "$_hi7" ]; then
    _capped=1
    [ "$_cx7" -lt "$_sx7" ] && { _sx7=$_cx7; _sm7=$_cm7; }
  fi
  if [ "$_capped" = "1" ]; then
    printf '0 %s %s\n4 %s %s\n7 %s %s\n' "$_sm0" "$_sx0" "$_sm4" "$_sx4" "$_sm7" "$_sx7" \
      > "$CPU_BYPASS_LAST.tmp" 2>/dev/null
    mv "$CPU_BYPASS_LAST.tmp" "$CPU_BYPASS_LAST" 2>/dev/null
    _fg=$(foreground_package)
    [ -n "$_fg" ] && echo "$_fg" > "$CPU_BYPASS_PKG" 2>/dev/null
    [ "$_hi0" -gt 0 ] && cpu_powerhal_write 0 "${_cm0:-$_lo0}" "$_hi0"
    [ "$_hi4" -gt 0 ] && cpu_powerhal_write 4 "${_cm4:-$_lo4}" "$_hi4"
    [ "$_hi7" -gt 0 ] && cpu_powerhal_write 7 "${_cm7:-$_lo7}" "$_hi7"
  fi
}

cpu_bypass_daemon() {
  ensure_root
  ensure_state_dir
  trap 'if [ "$(cat "$CPU_BYPASS_PID" 2>/dev/null)" = "$$" ]; then rm -f "$CPU_BYPASS_PID"; fi' EXIT
  trap 'exit 0' INT TERM
  echo $$ > "$CPU_BYPASS_PID"
  log_msg "$CPU_BYPASS_LOG" "=== POWERHAL CPU bypass INICIO (pid $$) ==="
  cpu_powerhal_sync_once
  while [ -f "$CPU_BYPASS_PID" ] && [ "$(cat "$CPU_BYPASS_PID" 2>/dev/null)" = "$$" ]; do
    cpu_powerhal_sync_once
    sleep 0.5
  done
  log_msg "$CPU_BYPASS_LOG" "=== POWERHAL CPU bypass FIN (pid $$) ==="
}

cpu_bypass_start() {
  if daemon_alive "$CPU_BYPASS_PID" __cpubypass >/dev/null; then
    return 0
  fi
  rm -f "$CPU_BYPASS_PID"
  spawn_daemon "$CPU_BYPASS_LOG" __cpubypass
  wait_pidfile "$CPU_BYPASS_PID" __cpubypass
  if [ $? -ne 0 ]; then
    echo "error=powerhal_cpu_start_failed"
    return 1
  fi
  return 0
}

powerhal_cpu_bypass_enable() {
  cpu_powerhal_available || fail powerhal_cpu_unavailable
  ensure_state_dir
  cpu_powerhal_sync_once
  cpu_bypass_start || return 1
  return 0
}

powerhal_cpu_restore() {
  stop_pidfile_daemon "$CPU_BYPASS_PID" __cpubypass
  if [ -w "$CPU_POWERHAL_FREQ" ]; then
    _cur_fg=$(foreground_package)
    _saved_fg=$(cat "$CPU_BYPASS_PKG" 2>/dev/null)
    # Re-apply factory app caps only if the same foreground app was being capped;
    # otherwise return to the idle hardware maxima.
    if [ -s "$CPU_BYPASS_LAST" ] && [ -n "$_cur_fg" ] && [ "$_cur_fg" = "$_saved_fg" ]; then
      while read -r _idx _mn _mx; do
        [ -n "${_idx:-}" ] && cpu_powerhal_write "$_idx" "$_mn" "$_mx" || true
      done < "$CPU_BYPASS_LAST"
    else
      for _p in $POL; do
        _mn=$(hwmin "$_p"); _mx=$(hwmax "$_p")
        [ -n "$_mn" ] && [ -n "$_mx" ] && cpu_powerhal_write "$_p" "$_mn" "$_mx" || true
      done
    fi
  fi
  rm -f "$CPU_BYPASS_LAST" "$CPU_BYPASS_LAST.tmp" "$CPU_BYPASS_PKG" "$STATE_DIR/cpu_bypass.ts" 2>/dev/null
}

powerhal_cpu_apply() { # 1|0
  if [ "${1:-0}" = "1" ]; then
    powerhal_cpu_bypass_enable
  else
    powerhal_cpu_restore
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
  powerhal_restore
  powerhal_cpu_restore
  refresh_stop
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

# ---------------------------------------------------------------- Refresh rate
# HyperOS refreshes dynamically (panel supports 30/60/90/120 Hz). A watchdog
# pins the chosen rate through display mode + settings and re-applies if the
# system drifts. Stopping clears the user-preferred mode and our settings
# overrides so the system returns to automatic refresh.
refresh_setting() { # namespace key value
  _cur=$(settings get "$1" "$2" 2>/dev/null)
  if [ "$_cur" != "$3" ]; then
    settings put "$1" "$2" "$3" >/dev/null 2>&1 && log_msg "$REFRESH_LOG" "settings $1/$2: $_cur -> $3"
  fi
}
refresh_resetprop() { # key value
  if [ -x /data/adb/ksu/bin/resetprop ]; then
    /data/adb/ksu/bin/resetprop "$1" "$2" 2>/dev/null
  elif command -v resetprop >/dev/null 2>&1; then
    resetprop "$1" "$2" 2>/dev/null
  fi
}
refresh_apply_props() {
  refresh_resetprop persist.sys.smartpower.display_camera_fps_enable false
  refresh_resetprop ro.vendor.fps.switch.thermal false
  refresh_resetprop ro.vendor.display.video_or_camera_fps.support false
}
refresh_apply_settings() { # hz
  _r_hz=$1
  # Write peak before min so the transient min>peak combination never occurs.
  refresh_setting system thermal_limit_refresh_rate "$_r_hz"
  refresh_setting system peak_refresh_rate "$_r_hz"
  refresh_setting secure user_refresh_rate "$_r_hz"
  refresh_setting secure miui_refresh_rate "$_r_hz"
  refresh_setting system min_refresh_rate "$_r_hz"
  refresh_setting secure support_highfps 1
  refresh_setting system is_smart_fps 0
}
refresh_apply_display() { # hz
  _r_hz=$1
  _r_w=$REFRESH_W
  _r_h=$REFRESH_H
  _r_dims=$(dumpsys SurfaceFlinger 2>/dev/null | grep -m1 'activeMode=' | sed -n 's/.*resolution=\([0-9][0-9]*\)x\([0-9][0-9]*\).*/\1 \2/p')
  if [ -n "$_r_dims" ]; then
    set -- $_r_dims
    [ -n "${1:-}" ] && [ -n "${2:-}" ] && { _r_w=$1; _r_h=$2; }
  fi
  # DisplayManager matches the fps float exactly (e.g. 120.00001, not 120),
  # so take the real mode fps from the HAL's supportedModes list.
  _r_rate=$(dumpsys display 2>/dev/null | grep -m1 'DisplayDeviceInfo{"' \
    | grep -o 'fps=[0-9.]*' | sed 's/^fps=//' \
    | awk -v t="$_r_hz" '{ d=$1-t; if (d<0) d=-d; if (d<0.05) { print $1; exit } }')
  [ -n "$_r_rate" ] || _r_rate=$_r_hz
  cmd display set-user-preferred-display-mode "$_r_w" "$_r_h" "$_r_rate" >/dev/null 2>&1
  cmd display set-match-content-frame-rate-pref 0 >/dev/null 2>&1
}
refresh_current_hz() {
  dumpsys SurfaceFlinger 2>/dev/null | grep -m1 'activeMode=' | sed -n 's/.*vsyncRate=\([0-9.]*\).*/\1/p'
}
refresh_store_hz() {
  _r_cur=$(refresh_current_hz)
  [ -n "$_r_cur" ] && echo "$_r_cur" > "$REFRESH_HZ" 2>/dev/null
}
refresh_hz_matches() { # target current
  awk -v t="$1" -v c="${2:-}" 'BEGIN { if (c == "") exit 1; d = t - c; if (d < 0) d = -d; exit !(d <= 1.5) }'
}
refresh_legacy_stop() {
  stop_pidfile_daemon "$LEGACY_F120_PID" __force120
  rm -f "$LEGACY_F120_HZ" 2>/dev/null
}

refresh_daemon() { # hz
  ensure_root
  ensure_state_dir
  _target=${1:-120}
  case "$_target" in 30|60|90|120) : ;; *) _target=120;; esac
  trap 'if [ "$(cat "$REFRESH_PID" 2>/dev/null)" = "$$" ]; then rm -f "$REFRESH_PID"; fi' EXIT
  trap 'exit 0' INT TERM
  echo $$ > "$REFRESH_PID"
  echo "$_target" > "$REFRESH_TARGET" 2>/dev/null
  log_msg "$REFRESH_LOG" "=== refresh ${_target} Hz INICIO (pid $$) ==="
  refresh_apply_props
  refresh_apply_settings "$_target"
  refresh_apply_display "$_target"
  refresh_store_hz
  _i=0
  while [ -f "$REFRESH_PID" ] && [ "$(cat "$REFRESH_PID" 2>/dev/null)" = "$$" ]; do
    _tf=$(cat "$REFRESH_TARGET" 2>/dev/null)
    [ "$_tf" = "$_target" ] || break
    refresh_setting system thermal_limit_refresh_rate "$_target"
    refresh_setting system min_refresh_rate "$_target"
    refresh_setting system peak_refresh_rate "$_target"
    refresh_setting secure user_refresh_rate "$_target"
    refresh_setting secure miui_refresh_rate "$_target"
    _i=$((_i + 1))
    if [ $((_i % 10)) -eq 0 ]; then
      _cur_hz=$(refresh_current_hz)
      [ -n "$_cur_hz" ] && echo "$_cur_hz" > "$REFRESH_HZ" 2>/dev/null
      if ! refresh_hz_matches "$_target" "${_cur_hz:-}"; then
        log_msg "$REFRESH_LOG" "SF en ${_cur_hz:-?} Hz -> re-forzado ${_target} Hz"
        refresh_apply_display "$_target"
      fi
    fi
    sleep 2
  done
  log_msg "$REFRESH_LOG" "=== refresh FIN (pid $$) ==="
}

refresh_start() { # hz
  _hz=${1:-}
  case "$_hz" in 30|60|90|120) : ;; *) echo "error=invalid_refresh_rate"; return 1;; esac
  ensure_state_dir
  refresh_legacy_stop
  if daemon_alive "$REFRESH_PID" __refresh >/dev/null; then
    _cur_target=$(cat "$REFRESH_TARGET" 2>/dev/null)
    if [ "$_cur_target" = "$_hz" ]; then
      return 0
    fi
    stop_pidfile_daemon "$REFRESH_PID" __refresh
  fi
  rm -f "$REFRESH_PID"
  echo "$_hz" > "$REFRESH_TARGET" 2>/dev/null
  # Apply immediately so the UI reflects the change without waiting for a poll.
  refresh_apply_props
  refresh_apply_settings "$_hz"
  refresh_apply_display "$_hz"
  spawn_daemon "$REFRESH_LOG" __refresh "$_hz"
  wait_pidfile "$REFRESH_PID" __refresh
  if [ $? -ne 0 ]; then
    echo "error=refresh_start_failed"
    return 1
  fi
  return 0
}

refresh_stop() {
  stop_pidfile_daemon "$REFRESH_PID" __refresh
  refresh_legacy_stop
  rm -f "$REFRESH_HZ" "$REFRESH_TARGET" 2>/dev/null
  cmd display clear-user-preferred-display-mode >/dev/null 2>&1
  settings delete system thermal_limit_refresh_rate >/dev/null 2>&1
  settings delete system min_refresh_rate >/dev/null 2>&1
  settings delete system peak_refresh_rate >/dev/null 2>&1
  settings delete secure user_refresh_rate >/dev/null 2>&1
  settings delete secure miui_refresh_rate >/dev/null 2>&1
  return 0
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
  pid_file_alive "$CPU_BYPASS_PID" && echo "cpu.powerhal_bypass=1" || echo "cpu.powerhal_bypass=0"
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
  pid_file_alive "$REFRESH_PID" && echo "refresh.active=1" || echo "refresh.active=0"
  echo "refresh.hz=$(cat "$REFRESH_HZ" 2>/dev/null)"
  echo "refresh.target=$(cat "$REFRESH_TARGET" 2>/dev/null)"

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
  # gov min0 max0 min4 max4 min7 max7 gpuMode oppIdx thermal releaseQos watch refreshHz guardOn guardLimit powerhalGpuBypass powerhalCpuBypass
  [ $# -ge 16 ] || fail invalid_args
  _gov=$1; _m0=$2; _x0=$3; _m4=$4; _x4=$5; _m7=$6; _x7=$7
  _gpu_mode=$8; _opp=$9; _thermal=${10}; _release=${11}
  _watch=${12}; _refresh=${13}; _gon=${14}; _glimit=${15}
  _pbypass=${16}; _cpubypass=${17:-0}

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
  case "$_refresh" in
    0) : ;;
    1) _refresh=120 ;;
    30|60|90|120) : ;;
    *) fail invalid_refresh_rate ;;
  esac
  case "$_pbypass" in 0|1) : ;; *) _pbypass=0;; esac
  if [ "$_pbypass" = "1" ]; then
    [ -w "$GPU_LIMIT_TABLE" ] || fail powerhal_unavailable
  fi
  case "$_cpubypass" in 0|1) : ;; *) _cpubypass=0;; esac
  if [ "$_cpubypass" = "1" ]; then
    cpu_powerhal_available || fail powerhal_cpu_unavailable
  fi

  ensure_state_dir
  stop_watch
  stop_guard_daemon

  powerhal_cpu_apply "$_cpubypass" || exit 1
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
  echo "powerhal_cpu_bypass=$_cpubypass"

  if [ "$_refresh" = "0" ]; then
    refresh_stop
  else
    refresh_start "$_refresh" || exit 1
  fi
  echo "refresh=$_refresh"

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
  # gov min0 max0 min4 max4 min7 max7 thermal releaseQos watch guardOn guardLimit cpuPowerhalBypass
  [ $# -ge 12 ] || fail invalid_args
  _gov=$1; _m0=$2; _x0=$3; _m4=$4; _x4=$5; _m7=$6; _x7=$7
  _thermal=$8; _release=$9; _watch=${10}; _gon=${11}; _glimit=${12}
  _cpubypass=${13:-0}
  gov_available "$_gov" || fail invalid_governor
  case "$_cpubypass" in 0|1) : ;; *) _cpubypass=0;; esac
  if [ "$_cpubypass" = "1" ]; then
    cpu_powerhal_available || fail powerhal_cpu_unavailable
  fi
  ensure_state_dir
  stop_watch
  powerhal_cpu_apply "$_cpubypass" || exit 1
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
  echo "powerhal_cpu_bypass=$_cpubypass"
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
  refresh_stop
  powerhal_cpu_restore
  powerhal_restore
  cpu_stock
  reset_gpu_nodes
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

cmd_powerhal_cpu_bypass() {
  # 1/on  = keep CPU POWERHAL caps at hardware maxima for every app/game
  # 0/off = stop daemon and restore the last per-app caps seen (factory state)
  ensure_state_dir
  case "${1:-}" in
    1|on|bypass)
      powerhal_cpu_bypass_enable || exit 1
      echo "powerhal_cpu=1"
      ;;
    0|off|restore)
      powerhal_cpu_restore
      echo "powerhal_cpu=0"
      ;;
    *) fail invalid_args;;
  esac
}

cmd_refresh_rate() {
  ensure_state_dir
  case "${1:-off}" in
    off|0|stop)
      refresh_stop
      echo "refresh=0"
      ;;
    30|60|90|120)
      refresh_start "$1" || exit 1
      echo "refresh=$1"
      ;;
    *) fail invalid_refresh_rate;;
  esac
}

cmd_force120() {
  # Legacy alias kept for scripts from v1.0/v1.1.
  ensure_state_dir
  case "${1:-start}" in
    start|restart) cmd_refresh_rate 120;;
    stop) cmd_refresh_rate off;;
    status)
      pid_file_alive "$REFRESH_PID" && echo "f120=1" || echo "f120=0"
      echo "refresh.hz=$(cat "$REFRESH_HZ" 2>/dev/null)"
      ;;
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
  profile-apply <gov> <min0> <max0> <min4> <max4> <min7> <max7> <gpuMode> <oppIdx> <thermal> <releaseQos> <watch> <refreshHz> <guardOn> <guardLimit> <powerhalGpuBypass> <powerhalCpuBypass>
  cpu-manual <gov> <min0> <max0> <min4> <max4> <min7> <max7> <thermal> <releaseQos> <watch> <guardOn> <guardLimit> <powerhalCpuBypass>
  gpu-opp <idx> <guardOn> <guardLimit>
  gpu-stock
  restore-all
  watch-stop
  guard-set <0|1> <limitC>
  powerhal-bypass <0|1>
  powerhal-cpu-bypass <0|1>
  refresh-rate <30|60|90|120|off>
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
  powerhal-cpu-bypass) cmd_powerhal_cpu_bypass "$@";;
  refresh-rate) cmd_refresh_rate "$@";;
  force120) cmd_force120 "$@";;
  __watch) watch_daemon;;
  __guard) guard_daemon "${1:-72}";;
  __cpubypass) cpu_bypass_daemon;;
  __refresh) refresh_daemon "${1:-120}";;
  *) fail unknown_command;;
esac
