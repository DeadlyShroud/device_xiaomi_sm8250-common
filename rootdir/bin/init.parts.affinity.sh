#!/vendor/bin/sh
#
# SPDX-FileCopyrightText: 2026 The LineageOS Project
# SPDX-License-Identifier: Apache-2.0
#

export PATH=/vendor/bin:/system/bin:$PATH

pkg=$(getprop sys.parts.affinity.pkg)
mask=$(getprop sys.parts.affinity.mask)
threads=$(getprop sys.parts.affinity.threads)
worker_mask=$(getprop sys.parts.affinity.worker_mask)

# Validate inputs strictly
case "$pkg" in
    ""|*[!A-Za-z0-9._]*) exit 0 ;;
esac

case "$mask" in
    ""|*[!0-9a-fA-F]*) exit 0 ;;
esac

if [ -n "$worker_mask" ]; then
    case "$worker_mask" in
        *[!0-9a-fA-F]*) worker_mask="" ;;
    esac
fi

[ -n "$threads" ] || exit 0

# Normalize thread filter patterns (comma-separated, lowercase)
lower() {
    echo "$1" | tr 'A-Z' 'a-z'
}

patterns=$(lower "$threads")

match_thread() {
    name=$(lower "$1")
    [ "$patterns" = "*" ] && return 0
    old_ifs=$IFS
    IFS=','
    for pat in $patterns; do
        IFS=$old_ifs
        [ -z "$pat" ] && continue
        case "$name" in
            *"$pat"*) return 0 ;;
        esac
    done
    IFS=$old_ifs
    return 1
}

pids=$(pidof "$pkg" 2>/dev/null)
[ -n "$pids" ] || exit 0

for pid in $pids; do
    [ -d "/proc/$pid/task" ] || continue
    for tdir in /proc/$pid/task/*; do
        tid=${tdir##*/}
        [ -r "$tdir/comm" ] || continue
        comm=$(cat "$tdir/comm" 2>/dev/null)
        [ -n "$comm" ] || continue
        if match_thread "$comm"; then
            taskset -p "$mask" "$tid" >/dev/null 2>&1
        elif [ -n "$worker_mask" ]; then
            taskset -p "$worker_mask" "$tid" >/dev/null 2>&1
        fi
    done
done
