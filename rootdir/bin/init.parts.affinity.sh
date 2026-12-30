#!/vendor/bin/sh
#
# SPDX-FileCopyrightText: 2026 The LineageOS Project
# SPDX-License-Identifier: Apache-2.0
#

export PATH=/vendor/bin:/system/bin:$PATH

pkg=$(getprop sys.parts.affinity.pkg)
count=$(getprop sys.parts.affinity.count)
worker_mask=$(getprop sys.parts.affinity.worker_mask)

# Validate package name strictly
case "$pkg" in
    ""|*[!A-Za-z0-9._]*) exit 0 ;;
esac

# Validate optional fallback worker mask
if [ -n "$worker_mask" ]; then
    case "$worker_mask" in
        *[!0-9a-fA-F]*) worker_mask="" ;;
    esac
fi

# Validate rule count (1..16)
case "$count" in
    ""|*[!0-9]*) exit 0 ;;
esac
[ "$count" -ge 1 ] 2>/dev/null || exit 0
[ "$count" -le 16 ] 2>/dev/null || count=16

lower() {
    echo "$1" | tr 'A-Z' 'a-z'
}

# Preload ordered rules: each property sys.parts.affinity.rN is "pat1,pat2:hexmask"
rules=""
i=0
while [ "$i" -lt "$count" ]; do
    entry=$(getprop "sys.parts.affinity.r${i}")
    i=$((i + 1))
    [ -n "$entry" ] || continue
    case "$entry" in
        *:*) ;;
        *) continue ;;
    esac
    rmask=${entry##*:}
    rpats=${entry%:*}
    [ -n "$rpats" ] || continue
    case "$rmask" in
        ""|*[!0-9a-fA-F]*) continue ;;
    esac
    rpats_lc=$(lower "$rpats")
    if [ -z "$rules" ]; then
        rules="${rpats_lc}:${rmask}"
    else
        rules="${rules}
${rpats_lc}:${rmask}"
    fi
done

[ -n "$rules" ] || [ -n "$worker_mask" ] || exit 0

match_patterns() {
    local tname="$1"
    local plist="$2"
    [ "$plist" = "*" ] && return 0
    local p_ifs=$IFS
    local pat
    IFS=','
    for pat in $plist; do
        IFS=$p_ifs
        # Strip leading/trailing wildcards so e.g. RenderThread* matches RenderThread-1
        pat=${pat#\*}
        pat=${pat%\*}
        [ -z "$pat" ] && continue
        case "$tname" in
            *"$pat"*) return 0 ;;
        esac
    done
    IFS=$p_ifs
    return 1
}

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
[ -n "$pids" ] || exit 0

for pid in $pids; do
    [ -d "/proc/$pid/task" ] || continue
    for tdir in /proc/$pid/task/*; do
        tid=${tdir##*/}
        [ -r "$tdir/comm" ] || continue
        comm=$(cat "$tdir/comm" 2>/dev/null)
        [ -n "$comm" ] || continue
        comm_lc=$(lower "$comm")
        matched=""
        r_ifs=$IFS
        IFS='
'
        for rule in $rules; do
            IFS=$r_ifs
            rpats=${rule%:*}
            rmask=${rule##*:}
            if match_patterns "$comm_lc" "$rpats"; then
                taskset -p "$rmask" "$tid" >/dev/null 2>&1
                matched=1
                break
            fi
        done
        IFS=$r_ifs
        if [ -z "$matched" ] && [ -n "$worker_mask" ]; then
            taskset -p "$worker_mask" "$tid" >/dev/null 2>&1
        fi
    done
done
