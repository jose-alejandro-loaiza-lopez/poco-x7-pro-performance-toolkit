#!/system/bin/sh
# rodin.sh - Motor embebido de Rodin Control para POCO X7 Pro (rodin / MT6899 / Mali-G720 MC7).
# Se ejecuta como root. Todo es runtime/data: no toca boot, kernel, DT ni AVB.
# Motor shell embebido para Rodin Control.

set -u
umask 077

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
REFRESH_SAVED=$STATE_DIR/refresh.saved
REFRESH_PREF_FILE=$STATE_DIR/refresh.preferred
BOOT_ID_FILE=$STATE_DIR/boot.id
REFRESH_W=1220
REFRESH_H=2712
LEGACY_F120_PID=$STATE_DIR/force120.pid
LEGACY_F120_HZ=$STATE_DIR/force120.hz
LEGACY_F120_REF_PID=/data/local/tmp/force120.pid

isnum() { case "${1:-}" in ''|*[!0-9]*) return 1;; *) return 0;; esac; }
negisnum() { case "${1:-}" in ''|-) return 1;; -*) case "${1#-}" in *[!0-9]*) return 1;; esac;; *[!0-9]*) return 1;; esac; return 0; }

# Read a single-line sysfs/procfs file using the shell builtin (no cat fork).
rd() {
  RV=""
  if [ -r "$1" ]; then
    IFS= read -r RV < "$1" 2>/dev/null || RV=""
  fi
}
rddef() {
  rd "$1"
  [ -n "$RV" ] || RV=$2
}

fail() { echo "error=$1"; exit 1; }

ensure_root() {
  [ "$(id -u 2>/dev/null)" = "0" ] || fail not_root
}

ensure_state_dir() {
  if [ -L "$STATE_DIR" ]; then rm -f "$STATE_DIR" 2>/dev/null || return 1; fi
  if [ -e "$STATE_DIR" ] && [ "$(stat -c %u "$STATE_DIR" 2>/dev/null || echo -1)" != "0" ]; then
    rm -rf "$STATE_DIR" 2>/dev/null || return 1
  fi
  mkdir -p "$STATE_DIR" 2>/dev/null || return 1
  chown root:root "$STATE_DIR" 2>/dev/null || return 1
  chmod 700 "$STATE_DIR" 2>/dev/null || return 1
  for _sf in "$STATE_DIR"/* "$STATE_DIR"/.[!.]* "$STATE_DIR"/..?*; do
    if [ -L "$_sf" ]; then rm -f "$_sf" 2>/dev/null || return 1; fi
  done
}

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
  isnum "${1:-}" || fail invalid_opp_index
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
  [ -f "$1" ] && [ ! -L "$1" ] && [ -s "$1" ] || return 1
  [ "$(stat -c %u "$1" 2>/dev/null || echo -1)" = "0" ] || return 1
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
  [ -f "$1" ] && [ ! -L "$1" ] && [ -s "$1" ] || return 1
  [ "$(stat -c %u "$1" 2>/dev/null || echo -1)" = "0" ] || return 1
  IFS= read -r _p < "$1" 2>/dev/null || return 1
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
  rd "$BATT_STATUS"
  case "$RV" in Charging|Full) return 0;; esac
  for n in $CHG_ONLINE; do
    rd "$n"
    [ -n "$RV" ] && [ "$RV" != "0" ] && return 0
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
  refresh_pref_read
  if [ "$REFRESH_PREF" != "off" ]; then
    refresh_start "$REFRESH_PREF" >/dev/null 2>&1 || true
  fi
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
# Apply the chosen rate once through Android's persistent preferred display
# mode + matching system refresh settings. No watchdog/daemon is spawned:
# DisplayManager keeps the preferred mode pinned by itself. Stock values are
# saved the first time forcing is enabled and restored on Auto/stock.
refresh_setting() { # namespace key value
  _rf_cur=$(settings get "$1" "$2" 2>/dev/null)
  if [ "$_rf_cur" != "$3" ]; then
    settings put "$1" "$2" "$3" >/dev/null 2>&1 && log_msg "$REFRESH_LOG" "settings $1/$2: $_rf_cur -> $3"
  fi
}
refresh_delete_setting() { # namespace key
  _rf_cur=$(settings get "$1" "$2" 2>/dev/null)
  if [ -n "$_rf_cur" ] && [ "$_rf_cur" != "null" ]; then
    settings delete "$1" "$2" >/dev/null 2>&1 && log_msg "$REFRESH_LOG" "settings $1/$2 deleted"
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
  _rf_hz=$1
  refresh_setting system thermal_limit_refresh_rate "$_rf_hz"
  refresh_setting system peak_refresh_rate "$_rf_hz"
  refresh_setting secure user_refresh_rate "$_rf_hz"
  refresh_setting secure miui_refresh_rate "$_rf_hz"
  refresh_setting system min_refresh_rate "$_rf_hz"
  refresh_setting secure support_highfps 1
  refresh_setting system is_smart_fps 0
}
refresh_apply_display() { # hz
  _rf_hz=$1
  _rf_w=$REFRESH_W
  _rf_h=$REFRESH_H
  _rf_dims=$(dumpsys SurfaceFlinger 2>/dev/null | grep -m1 'activeMode=' | sed -n 's/.*resolution=\([0-9][0-9]*\)x\([0-9][0-9]*\).*/\1 \2/p')
  if [ -n "$_rf_dims" ]; then
    set -- $_rf_dims
    [ -n "${1:-}" ] && [ -n "${2:-}" ] && { _rf_w=$1; _rf_h=$2; }
  fi
  # DisplayManager matches the fps float exactly (e.g. 120.00001, not 120),
  # so take the real mode fps from the HAL's supportedModes list.
  _rf_rate=$(dumpsys display 2>/dev/null | grep -m1 'DisplayDeviceInfo{"' \
    | grep -o 'fps=[0-9.]*' | sed 's/^fps=//' \
    | awk -v t="$_rf_hz" '{ d=$1-t; if (d<0) d=-d; if (d<0.05) { print $1; exit } }')
  [ -n "$_rf_rate" ] || _rf_rate=$_rf_hz
  cmd display set-user-preferred-display-mode "$_rf_w" "$_rf_h" "$_rf_rate" >/dev/null 2>&1
  cmd display set-match-content-frame-rate-pref 0 >/dev/null 2>&1
}
refresh_current_hz() {
  dumpsys SurfaceFlinger 2>/dev/null | grep -m1 'activeMode=' | sed -n 's/.*vsyncRate=\([0-9.]*\).*/\1/p'
}
refresh_preferred_read() {
  _rf_pref=$(cmd display get-user-preferred-display-mode 2>/dev/null)
  case "$_rf_pref" in
    *null*|"") RF_PREF_HZ="";;
    *) RF_PREF_HZ=${_rf_pref##* } ; set -- $RF_PREF_HZ; RF_PREF_HZ=${1:-} ;;
  esac
}
refresh_preferred_matches() { # hz
  _rf_pi=${RF_PREF_HZ%%.*}
  [ -n "$_rf_pi" ] && [ "$_rf_pi" = "$1" ]
}
refresh_legacy_stop() {
  stop_pidfile_daemon "$REFRESH_PID" __refresh
  stop_pidfile_daemon "$LEGACY_F120_PID" __force120
  stop_pidfile_daemon "$LEGACY_F120_REF_PID" force120
  rm -f "$LEGACY_F120_HZ" 2>/dev/null
}
refresh_save_originals() {
  [ -s "$REFRESH_SAVED" ] && return 0
  _rf_tmp="$REFRESH_SAVED.tmp"
  : > "$_rf_tmp" 2>/dev/null || return 1
  for _rf_spec in \
    "system thermal_limit_refresh_rate" \
    "system peak_refresh_rate" \
    "system min_refresh_rate" \
    "secure user_refresh_rate" \
    "secure miui_refresh_rate" \
    "secure support_highfps" \
    "system is_smart_fps" \
    "global user_preferred_refresh_rate"
  do
    set -- $_rf_spec
    _rf_v=$(settings get "$1" "$2" 2>/dev/null)
    [ -n "$_rf_v" ] || _rf_v=null
    printf 'setting %s %s %s\n' "$1" "$2" "$_rf_v" >> "$_rf_tmp"
  done
  for _rf_pk in \
    persist.sys.smartpower.display_camera_fps_enable \
    ro.vendor.fps.switch.thermal \
    ro.vendor.display.video_or_camera_fps.support
  do
    _rf_pv=$(getprop "$_rf_pk" 2>/dev/null)
    [ -n "$_rf_pv" ] || _rf_pv=__unset__
    printf 'prop %s %s\n' "$_rf_pk" "$_rf_pv" >> "$_rf_tmp"
  done
  mv "$_rf_tmp" "$REFRESH_SAVED" 2>/dev/null
}
refresh_restore_originals() {
  [ -s "$REFRESH_SAVED" ] || return 0
  while read -r _rf_kind _rf_a _rf_b _rf_c; do
    case "$_rf_kind" in
      setting)
        if [ "$_rf_c" = "null" ] || [ -z "$_rf_c" ]; then
          refresh_delete_setting "$_rf_a" "$_rf_b"
        else
          refresh_setting "$_rf_a" "$_rf_b" "$_rf_c"
        fi
        ;;
      prop)
        [ "$_rf_b" = "__unset__" ] || refresh_resetprop "$_rf_a" "$_rf_b"
        ;;
    esac
  done < "$REFRESH_SAVED"
  rm -f "$REFRESH_SAVED" 2>/dev/null
}
refresh_delete_overrides() {
  refresh_delete_setting system thermal_limit_refresh_rate
  refresh_delete_setting system peak_refresh_rate
  refresh_delete_setting system min_refresh_rate
  refresh_delete_setting secure user_refresh_rate
  refresh_delete_setting secure miui_refresh_rate
  refresh_delete_setting global user_preferred_refresh_rate
}
refresh_saved_global_value() {
  SAVED_GLOBAL_REFRESH="__unset__"
  [ -s "$REFRESH_SAVED" ] || return 0
  while read -r _rf_kind _rf_a _rf_b _rf_c; do
    if [ "$_rf_kind" = "setting" ] && [ "$_rf_a" = "global" ] && [ "$_rf_b" = "user_preferred_refresh_rate" ]; then
      SAVED_GLOBAL_REFRESH=$_rf_c
    fi
  done < "$REFRESH_SAVED"
}
refresh_set_global_value() {
  case "${1:-__unset__}" in
    __unset__) : ;;
    null|"") settings delete global user_preferred_refresh_rate >/dev/null 2>&1 ;;
    *) settings put global user_preferred_refresh_rate "$1" >/dev/null 2>&1 ;;
  esac
}

refresh_start() { # hz
  _rf_target=${1:-}
  case "$_rf_target" in 60|90|120) : ;; *) echo "error=invalid_refresh_rate"; return 1;; esac
  ensure_state_dir
  refresh_legacy_stop
  refresh_save_originals || { echo "error=refresh_save_failed"; return 1; }
  refresh_apply_props
  refresh_apply_settings "$_rf_target"
  refresh_preferred_read
  if ! refresh_preferred_matches "$_rf_target"; then
    refresh_apply_display "$_rf_target"
  fi
  # Verify DisplayManager accepted the preferred mode before claiming success.
  refresh_preferred_read
  if ! refresh_preferred_matches "$_rf_target"; then
    log_msg "$REFRESH_LOG" "ERROR preferred=${RF_PREF_HZ:-none} target=${_rf_target}"
    echo "error=refresh_apply_failed"
    return 1
  fi
  # cmd display persists user_preferred_refresh_rate for the next boot; put the
  # stock value back while DisplayManager keeps the forced mode in memory, so
  # the force does not survive a reboot.
  refresh_saved_global_value
  refresh_set_global_value "$SAVED_GLOBAL_REFRESH"
  echo "$_rf_target" > "$REFRESH_TARGET" 2>/dev/null
  log_msg "$REFRESH_LOG" "=== refresh ${_rf_target} Hz aplicado (sin watchdog) ==="
  return 0
}

refresh_stop() {
  refresh_legacy_stop
  _rf_had_saved=0
  refresh_saved_global_value
  if [ -s "$REFRESH_SAVED" ]; then
    _rf_had_saved=1
    refresh_restore_originals
  elif [ -f "$REFRESH_TARGET" ] || [ -f "$REFRESH_HZ" ] || [ -f "$LEGACY_F120_HZ" ]; then
    refresh_delete_overrides
  fi
  rm -f "$REFRESH_HZ" "$REFRESH_TARGET" "$REFRESH_PID" "$REFRESH_SAVED" 2>/dev/null
  cmd display clear-user-preferred-display-mode >/dev/null 2>&1
  [ "$_rf_had_saved" = "1" ] && refresh_set_global_value "$SAVED_GLOBAL_REFRESH"
  return 0
}

# User's preferred panel rate from Settings, preserved for stock/watchdog restores.
refresh_store_pref() { # 0|off|auto|60|90|120
  case "${1:-off}" in
    0|off|auto|stop|"") _rf_pref_saved=off ;;
    60|90|120) _rf_pref_saved=$1 ;;
    *) return 1 ;;
  esac
  printf '%s\n' "$_rf_pref_saved" > "$REFRESH_PREF_FILE" 2>/dev/null
}

refresh_pref_read() {
  REFRESH_PREF=off
  if [ -r "$REFRESH_PREF_FILE" ]; then
    IFS= read -r REFRESH_PREF < "$REFRESH_PREF_FILE" 2>/dev/null || REFRESH_PREF=off
  fi
  case "$REFRESH_PREF" in
    60|90|120) : ;;
    *) REFRESH_PREF=off ;;
  esac
}

# Called on every engine command. If the kernel boot id changed since the last
# command, the phone rebooted: runtime tweaks are already back to stock, so
# discard stale pid/target files and undo any persisted refresh settings.
state_sync_boot() {
  rd /proc/sys/kernel/random/boot_id
  _boot_now=$RV
  [ -n "$_boot_now" ] || return 0
  _boot_prev=""
  if [ -s "$BOOT_ID_FILE" ]; then
    IFS= read -r _boot_prev < "$BOOT_ID_FILE" 2>/dev/null || _boot_prev=""
  fi
  if [ -n "$_boot_prev" ] && [ "$_boot_prev" != "$_boot_now" ]; then
    rm -f "$WATCH_PID" "$GUARD_PID" "$CPU_BYPASS_PID" "$REFRESH_PID" \
      "$LEGACY_F120_PID" "$LEGACY_F120_HZ" "$LEGACY_F120_REF_PID" \
      "$CPU_BYPASS_LAST" "$CPU_BYPASS_PKG" 2>/dev/null
    _boot_had_saved=0
    if [ -s "$REFRESH_SAVED" ]; then
      _boot_had_saved=1
      refresh_saved_global_value
      refresh_restore_originals
    elif [ -f "$REFRESH_TARGET" ] || [ -f "$REFRESH_HZ" ]; then
      refresh_delete_overrides
    fi
    rm -f "$REFRESH_HZ" "$REFRESH_TARGET" "$REFRESH_PID" "$REFRESH_SAVED" 2>/dev/null
    cmd display clear-user-preferred-display-mode >/dev/null 2>&1
    [ "$_boot_had_saved" = "1" ] && refresh_set_global_value "$SAVED_GLOBAL_REFRESH"
    log_msg "$REFRESH_LOG" "=== reinicio detectado: estado runtime limpiado ==="
  fi
  echo "$_boot_now" > "$BOOT_ID_FILE" 2>/dev/null
}

# ---------------------------------------------------------------- Snapshot
print_snapshot() {
  echo "ok=1"
  # The dispatcher already verified root before calling print_snapshot.
  echo "root=0"
  echo "device=$(getprop ro.product.device 2>/dev/null)"
  echo "sdk=$(getprop ro.build.version.sdk 2>/dev/null)"
  echo "mi_thermald=$(svc_state)"
  rd "$BASE/policy0/scaling_available_governors"
  _gov_list=""
  for _g in $RV; do
    _gov_list="${_gov_list:+$_gov_list,}$_g"
  done
  echo "govs=$_gov_list"
  if [ -r "$GPU_TBL" ]; then echo "gpu.present=1"; else echo "gpu.present=0"; fi

  for p in $POL; do
    d=$BASE/policy$p
    rddef "$d/scaling_cur_freq" 0; echo "cpu.$p.cur=$RV"
    rddef "$d/scaling_min_freq" 0; echo "cpu.$p.min=$RV"
    rddef "$d/scaling_max_freq" 0; echo "cpu.$p.max=$RV"
    rddef "$d/cpuinfo_min_freq" 0; echo "cpu.$p.hwmin=$RV"
    rddef "$d/cpuinfo_max_freq" 0; echo "cpu.$p.hwmax=$RV"
    rddef "$d/scaling_governor" unknown; echo "cpu.$p.gov=$RV"
    rd "$d/scaling_available_frequencies"
    _freq_list=""
    if [ -n "$RV" ]; then
      set -f
      _old_ifs=$IFS
      IFS=' '
      set -- $RV
      IFS=','
      _freq_list="$*"
      IFS=$_old_ifs
      set +f
    fi
    echo "cpu.$p.freqs=$_freq_list"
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
  rd "$GPU_F"; _fixraw=$RV
  case "$_fixraw" in
    *disabled*|"") _fix="-1,-1";;
    *index:*)
      _fixrest=${_fixraw#*index:}
      _pair=""
      for _ptok in $_fixrest; do _pair=$_ptok; break; done
      _f1=${_pair%%/*}; _f2=${_pair#*/}
      [ "$_f2" = "$_pair" ] && _f2=""
      case "$_f1" in ''|*[!0-9-]*) _f1=-1;; esac
      case "$_f2" in ''|*[!0-9-]*) _f2=-1;; esac
      _fix="$_f1,$_f2"
      ;;
    *)
      _fix=""
      for _ftok in $_fixraw; do
        _fix="${_fix:+$_fix,}$_ftok"
      done
      ;;
  esac
  echo "gpu.fix=${_fix:--1,-1}"

  # Read gpufreq_status once for both the PPM ceiling and real GPU frequency.
  _ceiling=-1
  _real=0
  if [ -r "$GPU_P" ]; then
    while IFS= read -r _line; do
      case "$_line" in
        *"PPM Ceiling"*)
          _tmp=${_line#*LimitIndex:}
          for _tok in $_tmp; do _ceiling=${_tok%,}; break; done
          ;;
        *"[GPU   REALOPP]"*)
          _tmp=${_line#*OutFreq:}
          for _tok in $_tmp; do _real=${_tok%,}; break; done
          ;;
      esac
    done < "$GPU_P"
  fi
  echo "gpu.ceiling=$_ceiling"
  # 1 = POWERHAL GPU limiter enabled (factory), 0 = evaded (switch 12 0 1), -1 = unknown
  _ph=""
  if [ -r "$GPU_LIMIT_TABLE" ]; then
    while IFS= read -r _line; do
      set -- $_line
      if [ "${2:-}" = "POWERHAL" ]; then _ph=${6:-}; break; fi
    done < "$GPU_LIMIT_TABLE"
  fi
  case "$_ph" in
    0) echo "gpu.powerhal=0";;
    1) echo "gpu.powerhal=1";;
    *) echo "gpu.powerhal=-1";;
  esac
  if pid_file_alive "$CPU_BYPASS_PID"; then
    echo "cpu.powerhal_bypass=1"
  else
    echo "cpu.powerhal_bypass=0"
  fi
  rddef "$GPU_C" -1; echo "gpu.cool=$RV"
  rddef "$GPU_D/max_freq" 0; _gmax=$RV; isnum "$_gmax" || _gmax=0
  rddef "$GPU_D/min_freq" 0; _gmin=$RV; isnum "$_gmin" || _gmin=0
  rddef "$GPU_D/cur_freq" 0; _gcur=$RV; isnum "$_gcur" || _gcur=0
  echo "gpu.max=$((_gmax / 1000))"
  echo "gpu.min=$((_gmin / 1000))"
  echo "gpu.cur=$((_gcur / 1000))"
  rddef "$GPU_D/governor" unknown; echo "gpu.gov=$RV"
  # GED reports "<opp_index> <freq_khz>" on rodin (e.g. "21 754000").
  rd /sys/kernel/ged/hal/current_freqency
  _gedfreq=${RV##* }
  isnum "$_gedfreq" || _gedfreq=0
  echo "gpu.ged=$_gedfreq"
  echo "gpu.real=$_real"
  rd "$GPU_UTIL"
  _util=${RV%% *}
  isnum "$_util" || _util=0
  echo "gpu.util=$_util"

  rd "$BATT_STATUS"
  _bs=""
  for _tok in $RV; do
    _bs="${_bs:+${_bs}_}$_tok"
  done
  echo "batt.status=${_bs:-unknown}"
  rddef "$BATT_CAP" -1; echo "batt.cap=$RV"
  charger_connected && echo "batt.charger=1" || echo "batt.charger=0"

  if pid_file_alive "$WATCH_PID"; then echo "watch.active=1"; else echo "watch.active=0"; fi
  rd "$WATCH_LAST"; echo "watch.last=$RV"
  if pid_file_alive "$GUARD_PID"; then echo "guard.active=1"; else echo "guard.active=0"; fi
  rddef "$GUARD_LIMIT_FILE" 72; echo "guard.limit=$RV"
  rd "$GUARD_LAST"; echo "guard.last=$RV"

  # Refresh forcing is a one-shot persistent preferred display mode: active when
  # the stored target matches DisplayManager's current user-preferred mode.
  rd "$REFRESH_TARGET"; _ref_target=$RV
  _ref_active=0
  case "$_ref_target" in
    60|90|120)
      refresh_preferred_read
      refresh_preferred_matches "$_ref_target" && _ref_active=1
      ;;
  esac
  echo "refresh.active=$_ref_active"
  _sf=$(dumpsys SurfaceFlinger 2>/dev/null | grep -m1 'activeMode=')
  _sf_hz=${_sf#*vsyncRate=}
  _sf_hz=${_sf_hz%% *}
  echo "refresh.hz=$_sf_hz"
  echo "refresh.target=$_ref_target"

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
  # gov min0 max0 min4 max4 min7 max7 gpuMode oppIdx thermal releaseQos watch refreshHz guardOn guardLimit powerhalGpuBypass powerhalCpuBypass preferredRefreshHz
  [ $# -ge 16 ] || fail invalid_args
  _gov=$1; _m0=$2; _x0=$3; _m4=$4; _x4=$5; _m7=$6; _x7=$7
  _gpu_mode=$8; _opp=$9; _thermal=${10}; _release=${11}
  _watch=${12}; _refresh=${13}; _gon=${14}; _glimit=${15}
  _pbypass=${16}; _cpubypass=${17:-0}; _pref=${18:-0}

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
    60|90|120) : ;;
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
  refresh_store_pref "$_pref" || true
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
  # gov min0 max0 min4 max4 min7 max7 thermal releaseQos watch guardOn guardLimit cpuPowerhalBypass preferredRefreshHz
  [ $# -ge 12 ] || fail invalid_args
  _gov=$1; _m0=$2; _x0=$3; _m4=$4; _x4=$5; _m7=$6; _x7=$7
  _thermal=$8; _release=$9; _watch=${10}; _gon=${11}; _glimit=${12}
  _cpubypass=${13:-0}
  _pref=${14:-0}
  gov_available "$_gov" || fail invalid_governor
  case "$_cpubypass" in 0|1) : ;; *) _cpubypass=0;; esac
  if [ "$_cpubypass" = "1" ]; then
    cpu_powerhal_available || fail powerhal_cpu_unavailable
  fi
  ensure_state_dir
  refresh_store_pref "$_pref" || true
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
      refresh_store_pref off || true
      echo "refresh=0"
      ;;
    60|90|120)
      refresh_start "$1" || exit 1
      refresh_store_pref "$1" || true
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
      refresh_preferred_read
      if [ -f "$REFRESH_TARGET" ] && refresh_preferred_matches "$(cat "$REFRESH_TARGET" 2>/dev/null)"; then
        echo "f120=1"
      else
        echo "f120=0"
      fi
      echo "refresh.hz=$(refresh_current_hz)"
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

cmd_battery_optimization_ignore() {
  # Disables both Android battery optimization and HyperOS/MIUI PowerKeeper
  # restrictions for the app. Runtime system settings only; nothing on boot,
  # AVB or system partitions is modified.
  _pkg=${1:-}
  case "$_pkg" in
    ""|*[!A-Za-z0-9._]*) fail invalid_args ;;
  esac

  # 1) Android Doze / battery-optimization whitelist.
  dumpsys deviceidle whitelist +"$_pkg" >/dev/null 2>&1 || fail battery_optimization_failed
  dumpsys deviceidle whitelist 2>/dev/null | grep -q ",${_pkg}," || fail battery_optimization_failed
  echo "android_battery_optimization=1"

  # 2) HyperOS/MIUI PowerKeeper per-app policy = No restrictions.
  if pm path com.miui.powerkeeper >/dev/null 2>&1; then
    _hy_uri="content://com.miui.powerkeeper.configure/userTable"
    _hy_row=$(content query --uri "$_hy_uri" --where "pkgName='$_pkg'" 2>/dev/null)
    if [ -n "$_hy_row" ] && ! printf '%s\n' "$_hy_row" | grep -q 'bgControl=noRestrict'; then
      content update --uri "$_hy_uri" --where "pkgName='$_pkg'" \
        --bind bgControl:s:noRestrict >/dev/null 2>&1
      _hy_row=$(content query --uri "$_hy_uri" --where "pkgName='$_pkg'" 2>/dev/null)
    fi
    if [ -z "$_hy_row" ]; then
      content insert --uri "$_hy_uri" \
        --bind userId:i:0 --bind pkgName:s:"$_pkg" \
        --bind bgControl:s:noRestrict --bind bgDelayMin:i:-2 >/dev/null 2>&1
      _hy_row=$(content query --uri "$_hy_uri" --where "pkgName='$_pkg'" 2>/dev/null)
    fi
    if printf '%s\n' "$_hy_row" | grep -q 'bgControl=noRestrict'; then
      echo "hyperos_no_restrict=1"
      # HyperOS background autostart permission (MIUIOP 10008), best effort.
      if cmd appops set "$_pkg" 10008 allow >/dev/null 2>&1; then
        echo "hyperos_autostart=1"
      else
        echo "hyperos_autostart=0"
      fi
    else
      fail hyperos_battery_failed
    fi
  else
    echo "hyperos_no_restrict=skip"
  fi

  echo "battery_optimization=1"
}

cmd_hyperos_game_tweak() {
  # HyperOS game frame-rate workaround: close running Game Turbo games,
  # revoke Battery & performance privacy authorization, clear its data,
  # uninstall Joyose for user 0 and re-enable Wild Boost (Game Turbo's game
  # optimize mode). Restore re-authorizes it and reinstalls Joyose.
  case "${1:-}" in 1|0) : ;; *) fail invalid_args ;; esac
  _pk=com.miui.powerkeeper
  _joy=com.xiaomi.joyose
  if [ "$1" = "1" ]; then
    # Close games that are still alive (foreground or background) so they
    # restart with the tweak applied on their next launch.
    _stopped=0
    _games=$(content query --uri content://com.miui.securitycenter.gamebooster/gamebooster 2>/dev/null \
      | sed -n 's/.*package_name=\([^, ]*\).*/\1/p') || _games=""
    _active=$(settings get secure gb_boosting_pkg_name 2>/dev/null || true)
    case "$_active" in ""|null) : ;; *) _games="$_games $_active" ;; esac
    for _g in $_games; do
      case "$_g" in ""|none|*[!A-Za-z0-9._]*) continue ;; esac
      if pidof "$_g" >/dev/null 2>&1; then
        am force-stop --user 0 "$_g" >/dev/null 2>&1 && _stopped=$((_stopped + 1))
      fi
    done
    settings put secure "privacy_status_${_pk}" 0 >/dev/null 2>&1 || fail hyperos_privacy_failed
    pm clear --user 0 "$_pk" >/dev/null 2>&1 || fail hyperos_clear_failed
    if pm path "$_joy" >/dev/null 2>&1; then
      pm uninstall -k --user 0 "$_joy" >/dev/null 2>&1 || fail hyperos_joyose_failed
    fi
    # Clearing PowerKeeper data resets Game Turbo's optimize mode. Re-apply
    # Wild Boost at the end through PowerKeeper's settings provider.
    settings put system game_toolbox_wild_mode 1 >/dev/null 2>&1 || true
    _wb_ok=0
    _wb_try=0
    while [ "$_wb_try" -lt 16 ]; do
      content call --uri content://com.miui.powerkeeper.configure/SimpleSettings/misc \
        --method PUT_misc --arg key_is_enable_optimize_game \
        --extra value:s:true --extra _user:i:0 >/dev/null 2>&1 || true
      _wb=$(content call --uri content://com.miui.powerkeeper.configure/SimpleSettings/misc \
        --method GET_misc --arg key_is_enable_optimize_game \
        --extra _user:i:0 2>/dev/null || true)
      case "$_wb" in
        *value=true*) _wb_ok=1; break ;;
      esac
      _wb_try=$((_wb_try + 1))
      sleep 0.5
    done
    [ "$_wb_ok" = "1" ] || fail hyperos_wild_boost_failed
    echo "hyperos_game_tweak=1"
    echo "privacy_status=0"
    echo "joyose_uninstalled=1"
    echo "games_stopped=$_stopped"
    echo "wild_boost=1"
  else
    settings put secure "privacy_status_${_pk}" 1 >/dev/null 2>&1 || fail hyperos_privacy_failed
    if ! pm path "$_joy" >/dev/null 2>&1; then
      cmd package install-existing --user 0 "$_joy" >/dev/null 2>&1 || fail hyperos_joyose_failed
    fi
    echo "hyperos_game_tweak=0"
    echo "privacy_status=1"
    echo "joyose_uninstalled=0"
  fi
}

usage() {
  cat <<'EOF'
Uso: rodin.sh <comando>
  snapshot
  opps
  profile-apply <gov> <min0> <max0> <min4> <max4> <min7> <max7> <gpuMode> <oppIdx> <thermal> <releaseQos> <watch> <refreshHz> <guardOn> <guardLimit> <powerhalGpuBypass> <powerhalCpuBypass> <preferredRefreshHz>
  cpu-manual <gov> <min0> <max0> <min4> <max4> <min7> <max7> <thermal> <releaseQos> <watch> <guardOn> <guardLimit> <powerhalCpuBypass> <preferredRefreshHz>
  gpu-opp <idx> <guardOn> <guardLimit>
  gpu-stock
  restore-all
  watch-stop
  guard-set <0|1> <limitC>
  powerhal-bypass <0|1>
  powerhal-cpu-bypass <0|1>
  refresh-rate <60|90|120|off>
  force120 <start|stop|restart|status>
  battery-optimization-ignore <package>
  hyperos-game-tweak <1|0>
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
ensure_state_dir || fail state_dir_failed
state_sync_boot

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
  battery-optimization-ignore) cmd_battery_optimization_ignore "$@";;
  hyperos-game-tweak) cmd_hyperos_game_tweak "$@";;
  __watch) watch_daemon;;
  __guard) guard_daemon "${1:-72}";;
  __cpubypass) cpu_bypass_daemon;;
  __refresh) exit 0;;
  *) fail unknown_command;;
esac
