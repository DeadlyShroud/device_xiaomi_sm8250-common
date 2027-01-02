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

# Preload ordered rules: each property sys.parts.affinity.rN is "pat1,pat2:hexmask"
rules=""
wildcard_mask=""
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
    # Fast-path: first rule matches everything, no need to read comm or check later rules
    if [ "$rpats" = "*" ]; then
        if [ -z "$rules" ]; then
            wildcard_mask="$rmask"
            break
        fi
    fi
    typeset -l rpats_lc="$rpats"
    if [ -z "$rules" ]; then
        rules="${rpats_lc}:${rmask}"
    else
        rules="${rules}
${rpats_lc}:${rmask}"
    fi
done

[ -n "$wildcard_mask" ] || [ -n "$rules" ] || [ -n "$worker_mask" ] || exit 0

match_patterns() {
    local tname="$1"
    local plist="$2"
    [ "$plist" = "*" ] && return 0
    local p_ifs=$IFS
    local pat
    IFS=','
    set -f
    for pat in $plist; do
        set +f
        IFS=$p_ifs
        # Strip leading/trailing wildcards so e.g. RenderThread* matches RenderThread-1
        pat=${pat#\*}
        pat=${pat%\*}
        [ -z "$pat" ] && continue
        case "$tname" in
            *"$pat"*) return 0 ;;
        esac
    done
    set +f
    IFS=$p_ifs
    return 1
}

find_pids() {
    local target="$1"
    local found=""
    found=$(pidof "$target" 2>/dev/null)
    if [ -n "$found" ]; then
        printf '%s' "$found"
        return 0
    fi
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
    if [ -n "$wildcard_mask" ]; then
        for tdir in /proc/$pid/task/*; do
            tid=${tdir##*/}
            [ -d "$tdir" ] || continue
            taskset -p "$wildcard_mask" "$tid" >/dev/null 2>&1
        done
        continue
    fi
    for tdir in /proc/$pid/task/*; do
        tid=${tdir##*/}
        [ -r "$tdir/comm" ] || continue
        comm=""
        IFS= read -r comm < "$tdir/comm" 2>/dev/null || continue
        [ -n "$comm" ] || continue
        typeset -l comm_lc="$comm"
        matched=""
        r_ifs=$IFS
        IFS='
'
        set -f
        for rule in $rules; do
            set +f
            IFS=$r_ifs
            rpats=${rule%:*}
            rmask=${rule##*:}
            if match_patterns "$comm_lc" "$rpats"; then
                taskset -p "$rmask" "$tid" >/dev/null 2>&1
                matched=1
                break
            fi
        done
        set +f
        IFS=$r_ifs
        if [ -z "$matched" ] && [ -n "$worker_mask" ]; then
            taskset -p "$worker_mask" "$tid" >/dev/null 2>&1
        fi
    done
done
