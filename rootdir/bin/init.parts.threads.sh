#!/vendor/bin/sh
#
# SPDX-FileCopyrightText: 2026 The LineageOS Project
# SPDX-License-Identifier: Apache-2.0
#

export PATH=/vendor/bin:/system/bin:$PATH

pkg=$(getprop sys.parts.tmon.pkg)

# Validate package name strictly
case "$pkg" in
    ""|*[!A-Za-z0-9._]*) exit 0 ;;
esac

# Increment monotonic sequence so readers know a new snapshot completed
seq=$(getprop vendor.parts.tmon.seq)
case "$seq" in
    ""|*[!0-9]*) seq=0 ;;
esac
seq=$((seq + 1))

find_pids() {
    local target="$1"
    local pdir cmd exact
    for pdir in /proc/[0-9]*; do
        [ -r "$pdir/cmdline" ] || continue
        cmd=""
        IFS= read -r cmd < "$pdir/cmdline" 2>/dev/null || true
        case "$cmd" in
            "$target")
                printf '%s ' "${pdir##*/}"
                ;;
            "$target"*)
                exact=$(tr '\0' '\n' < "$pdir/cmdline" 2>/dev/null | head -n 1)
                if [ "$exact" = "$target" ]; then
                    printf '%s ' "${pdir##*/}"
                fi
                ;;
        esac
    done
}

pids=$(find_pids "$pkg")
if [ -z "$pids" ]; then
    setprop vendor.parts.tmon.pkg "$pkg"
    setprop vendor.parts.tmon.pid "0"
    setprop vendor.parts.tmon.n "0"
    setprop vendor.parts.tmon.seq "$seq"
    exit 0
fi

# Inspect primary (first) PID
pid=${pids%% *}
if [ ! -d "/proc/$pid/task" ]; then
    setprop vendor.parts.tmon.pkg "$pkg"
    setprop vendor.parts.tmon.pid "0"
    setprop vendor.parts.tmon.n "0"
    setprop vendor.parts.tmon.seq "$seq"
    exit 0
fi

# Collect tid|comm|core|ticks (utime + stime) for every thread
rows=""
for tdir in /proc/$pid/task/*; do
    tid=${tdir##*/}
    [ -r "$tdir/stat" ] || continue
    stat=""
    read -r stat < "$tdir/stat" 2>/dev/null || continue
    # Strip "pid (comm)" using last ')' so spaces/parens inside comm are safe
    rest=${stat##*)}
    rest=${rest# }
    [ -n "$rest" ] || continue
    set -f
    # shellcheck disable=SC2086
    set -- $rest
    set +f
    # After state ($1), utime=$12, stime=$13, processor=$37
    utime=${12:-0}
    stime=${13:-0}
    core=${37:-0}
    case "$utime" in *[!0-9]*|"") utime=0 ;; esac
    case "$stime" in *[!0-9]*|"") stime=0 ;; esac
    case "$core" in *[!0-9]*|"") core=0 ;; esac
    ticks=$((utime + stime))

    comm=""
    if [ -r "$tdir/comm" ]; then
        read -r comm < "$tdir/comm" 2>/dev/null || true
    fi
    # Strip delimiter and truncate for property size limits
    comm=$(printf '%s' "$comm" | tr -d '|[:cntrl:]' | cut -c1-24)
    [ -n "$comm" ] || comm="tid-$tid"

    line="${tid}|${comm}|${core}|${ticks}"
    if [ -z "$rows" ]; then
        rows="$line"
    else
        rows="${rows}
${line}"
    fi
done

idx=0
if [ -n "$rows" ]; then
    top=$(printf '%s\n' "$rows" | sort -t'|' -k4,4nr | head -n 12)
    old_ifs=$IFS
    IFS='
'
    for row in $top; do
        IFS=$old_ifs
        tid=${row%%|*}
        mask="ff"
        tmask=$(taskset -p "$tid" 2>/dev/null)
        if [ -n "$tmask" ]; then
            cand=${tmask##* }
            case "$cand" in
                ""|*[!0-9a-fA-F]*) ;;
                *) mask=$cand ;;
            esac
        fi
        setprop "vendor.parts.tmon.${idx}" "${row}|${mask}"
        idx=$((idx + 1))
        IFS='
'
    done
    IFS=$old_ifs
fi

setprop vendor.parts.tmon.pkg "$pkg"
setprop vendor.parts.tmon.pid "$pid"
setprop vendor.parts.tmon.n "$idx"
setprop vendor.parts.tmon.seq "$seq"
