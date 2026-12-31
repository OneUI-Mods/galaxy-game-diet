#!/system/bin/sh
# ゲーム中の変更と復元を同じロックで直列化する。
MODDIR=${0%/*}
. "$MODDIR/common.sh" || exit 1
LOG_FILE="$MODDIR/last_event.log"
CPU_DIR=/sys/devices/system/cpu
RENICE=renice
[ ! -x /system/bin/renice ] || RENICE=/system/bin/renice

log_line() {
    printf '[%s] %s\n' "$(date '+%H:%M:%S')" "$*" >> "$LOG_FILE" || return 0
    if [ "$(wc -l < "$LOG_FILE")" -gt 100 ]; then
        tail -n 80 "$LOG_FILE" > "$LOG_FILE.tmp" && mv "$LOG_FILE.tmp" "$LOG_FILE"
    fi
    return 0
}

# 復元先は固定し、保存ファイルの内容をパスやコマンドとして解釈しない。
setting_path() {
    case "$1" in
        top_lat) path=/dev/cpuctl/top-app/cpu.uclamp.latency_sensitive; target=1 ;;
        sysbg_max) path=/dev/cpuctl/system-background/cpu.uclamp.max; target=$sysbg_uclamp_max ;;
        rest_cpus) path=/dev/cpuset/restricted/cpus; target=$restricted_target ;;
        swappiness) path="$PROC_DIR/sys/vm/swappiness"; target=$game_swappiness ;;
        stat_interval) path="$PROC_DIR/sys/vm/stat_interval"; target=60 ;;
        # 旧版の保存値は必ず sda に戻す。新版でも復元時に対象を選び直さない。
        read_ahead) read_ahead_path sda || return 1; target=128 ;;
        read_ahead_*) read_ahead_path "${1#read_ahead_}" || return 1; target=128 ;;
        *) return 1 ;;
    esac
}

write_setting() {
    [ -w "$path" ] && printf '%s\n' "$1" 2>/dev/null > "$path"
}

# コア番号と性能順が一致しない端末でも、現在の許可範囲内の低性能側の 2 コアだけを使う。
restricted_cpus() {
    awk -v allowed="$1" -v base="$CPU_DIR" '
        function expand(mask, cpus, ranges, ends, count, i, last, cpu) {
            count = split(mask, ranges, ",")
            for (i = 1; i <= count; i++) {
                if (ranges[i] !~ /^[0-9]+(-[0-9]+)?$/) exit 1
                last = split(ranges[i], ends, "-")
                for (cpu = ends[1] + 0; cpu <= ends[last] + 0; cpu++) cpus[cpu] = 1
            }
        }
        BEGIN {
            if ((getline online < (base "/online")) <= 0) exit 1
            expand(allowed, permitted)
            expand(online, active)
            for (cpu in active) {
                file = base "/cpu" cpu "/cpu_capacity"
                if ((getline capacity < file) <= 0 || capacity !~ /^[0-9]+$/ || capacity <= 0) exit 1
                close(file)
                if (!minimum || capacity < minimum) minimum = capacity
                capacities[cpu] = capacity
            }
            first = second = -1
            for (cpu in permitted) {
                if (capacities[cpu] != minimum) continue
                if (first < 0 || cpu + 0 < first) { second = first; first = cpu + 0 }
                else if (second < 0 || cpu + 0 < second) second = cpu + 0
            }
            if (second < 0) exit 1
            print first (second == first + 1 ? "-" : ",") second
        }
    '
}

save_baseline() {
    : > "$BASE_FILE.tmp" || return 1
    read_ahead_key=""
    if [ "$vm_io_tune" = 1 ] && select_read_ahead; then read_ahead_key="read_ahead_$device"; fi
    for setting in top_lat sysbg_max rest_cpus swappiness stat_interval $read_ahead_key; do
        case "$setting" in
            top_lat|sysbg_max|rest_cpus) [ "$cpu_focus" = 1 ] || continue ;;
            *) [ "$vm_io_tune" = 1 ] || continue ;;
        esac
        setting_path "$setting" || return 1
        [ -w "$path" ] && read_value "$path" && [ -n "$value" ] || continue
        if [ "$setting" = rest_cpus ]; then
            restricted_target=$(restricted_cpus "$value") || continue
            target=$restricted_target
        fi
        [ "$value" != "$target" ] || continue
        printf '%s=%s\n' "$setting" "$value" >> "$BASE_FILE.tmp" || return 1
    done
    mv "$BASE_FILE.tmp" "$BASE_FILE"
}

apply_settings() {
    # 書き込めなかった項目を除く。途中終了時は変更前の記録が丸ごと残る。
    : > "$BASE_FILE.tmp" || return 1
    while IFS= read -r line || [ -n "$line" ]; do
        setting_path "${line%%=*}" || return 1
        if write_setting "$target"; then
            printf '%s\n' "$line" >> "$BASE_FILE.tmp" || return 1
        else
            log_line "SKIP (${line%%=*})"
        fi
    done < "$BASE_FILE" || return 1
    mv "$BASE_FILE.tmp" "$BASE_FILE"
}

restore_settings() {
    [ -f "$BASE_FILE" ] || return 0
    : > "$BASE_FILE.tmp" || return 1
    while IFS= read -r line || [ -n "$line" ]; do
        original=${line#*=}
        if [ "$original" != "$line" ] && [ -n "$original" ] && setting_path "${line%%=*}"; then
            if read_value "$path" && [ "$value" = "$original" ]; then continue; fi
            if write_setting "$original"; then continue; fi
        fi
        printf '%s\n' "$line" >> "$BASE_FILE.tmp" || return 1
    done < "$BASE_FILE" || return 1
    mv "$BASE_FILE.tmp" "$BASE_FILE" && [ ! -s "$BASE_FILE" ]
}

boost_game_threads() {
    boosted=0
    [ "$thread_boost" = 1 ] && [ "$1" != manual ] || return 0
    # 同名プロセスをすべて調べ、各スレッドの走査には組み込み命令だけを使う。
    pids=$(ps -Ao PID,NAME 2>/dev/null | awk -v p="$1" '$2==p{print $1}')
    for main_pid in $pids; do
        is_number "$main_pid" && read_stat "$main_pid" || continue
        process_start=$stat_start
        for tdir in "$PROC_DIR/$main_pid/task"/*; do
            tid=${tdir##*/}
            is_number "$tid" || continue
            tname=""
            IFS= read -r tname 2>/dev/null < "$tdir/comm" || [ -n "$tname" ] || continue
            case "$tname" in
                UnityMain|UnityGfxDeviceW|UnityChoreograp|"Vulkan Submissi"|RenderThread|RHIThread|GameThread|kfg-pacer) ;;
                *) continue ;;
            esac
            read_stat "$main_pid/task/$tid" && [ "$stat_nice" -gt -4 ] || continue
            thread_start=$stat_start
            before=$stat_nice
            record="$CONF_DIR/nice.$main_pid.$tid.$process_start.$thread_start"
            first=0
            if [ ! -f "$record" ]; then
                # renice 直後に中断されても復元できるよう先に記録し、失敗時だけ取り消す。
                printf '%s %s %s %s %s\n' "$main_pid" "$tid" "$process_start" "$thread_start" "$before" > "$CONF_DIR/.nice.tmp" &&
                    mv "$CONF_DIR/.nice.tmp" "$record" || return 1
                first=1
            fi
            if read_stat "$main_pid" && [ "$stat_start" = "$process_start" ] &&
                read_stat "$main_pid/task/$tid" && [ "$stat_start" = "$thread_start" ] &&
                [ "$stat_nice" = "$before" ] && "$RENICE" -n "$((-4 - before))" -p "$tid" >/dev/null 2>&1; then
                boosted=$((boosted + 1))
            elif [ "$first" = 1 ]; then
                rm -f "$record" || return 1
            fi
        done
    done
    return 0
}

restore_thread() {
    original=""
    IFS=' ' read -r main_pid tid process_start thread_start original 2>/dev/null < "$1" || [ -n "$original" ] || return 1
    is_number "$main_pid" && is_number "$tid" && is_number "$process_start" &&
        is_number "$thread_start" && is_number "${original#-}" || return 1
    [ "$1" = "$CONF_DIR/nice.$main_pid.$tid.$process_start.$thread_start" ] || return 1
    # 消滅・再利用済みなら破棄する。まだ存在するが読み取れない場合は次回再試行する。
    if ! read_stat "$main_pid"; then [ ! -d "$PROC_DIR/$main_pid" ]; return; fi
    [ "$stat_start" = "$process_start" ] || return 0
    if ! read_stat "$main_pid/task/$tid"; then [ ! -d "$PROC_DIR/$main_pid/task/$tid" ]; return; fi
    [ "$stat_start" = "$thread_start" ] && [ "$stat_nice" != "$original" ] || return 0
    "$RENICE" -n "$((original - stat_nice))" -p "$tid" >/dev/null 2>&1
}

restore_threads() {
    thread_failed=0
    for record in "$CONF_DIR"/nice.*; do
        [ -f "$record" ] || continue
        restore_thread "$record" && rm "$record" || thread_failed=1
    done
    [ "$thread_failed" = 0 ]
}

apply_exit() {
    previous=""
    if read_value "$ACTIVE_FILE"; then previous=$value; fi
    : > "$PENDING_FILE" || return 1
    failed=0
    restore_settings || failed=1
    restore_threads || failed=1
    if [ "$failed" != 0 ]; then
        log_line "RESTORE_FAILED (${previous:-none}, reason=$1)"
        echo 'GGD_RESTORE_FAILED' >&2
        return 1
    fi
    rm -f "$BASE_FILE" "$ACTIVE_FILE" && rm -f "$PENDING_FILE" || return 1
    log_line "EXIT (${previous:-none}, reason=$1)"
}

apply_enter() {
    if [ -f "$ACTIVE_FILE" ]; then
        read_value "$ACTIVE_FILE" || return 1
        [ "$value" != "$1" ] || return 0
        apply_exit switch || return 1
        trim_cached_on_enter=0
        drop_slab_on_enter=0
    fi

    # 最初の変更より前に復元の必要性と元の値を永続化する。
    : > "$PENDING_FILE" && save_baseline && apply_settings || return 1
    if [ "$trim_cached_on_enter" = 1 ]; then am kill-all >/dev/null 2>&1 || true; fi
    if [ "$drop_slab_on_enter" = 1 ]; then
        printf '2\n' 2>/dev/null > "$PROC_DIR/sys/vm/drop_caches" || true
    fi
    boost_game_threads "$1" || return 1
    printf '%s\n' "$1" > "$ACTIVE_FILE.tmp" && mv "$ACTIVE_FILE.tmp" "$ACTIVE_FILE" &&
        rm -f "$PENDING_FILE" || return 1
    log_line "ENTER ($1): cpu=$cpu_focus(sysbg=$sysbg_uclamp_max) vm=$vm_io_tune(swap=$game_swappiness) trim=$trim_cached_on_enter slab=$drop_slab_on_enter tboost=$boosted"
}

reload_settings() {
    if [ "$enabled" = 0 ]; then
        apply_exit disabled
    elif [ -f "$ACTIVE_FILE" ]; then
        read_value "$ACTIVE_FILE" && [ -n "$value" ] || return 1
        current_game=$value
        apply_exit reload || return 1
        trim_cached_on_enter=0
        drop_slab_on_enter=0
        apply_enter "$current_game"
    else
        log_line "RELOAD: standby"
    fi
}

# 管理アプリからの追加分と直近の自動検出結果をロック内で統合する。
sync_auto_games() {
    candidates="$AUTO_LIST.candidates"
    installed="$AUTO_LIST.installed"
    : > "$candidates" || return 1
    if [ -f "$AUTO_LIST" ]; then
        cat "$AUTO_LIST" >> "$candidates" && printf '\n' >> "$candidates" || return 1
    fi
    if [ "$1" != sync-games ]; then
        : > "$INCLUDE_LIST.tmp" && : > "$EXCLUDE_LIST.tmp" || return 1
        while IFS= read -r line || [ -n "$line" ]; do
            package=${line#* }
            case "$package" in ''|*[!a-zA-Z0-9._]*) return 1 ;; esac
            case "$line" in
                "auto "*) output=$candidates ;;
                "include "*) output=$INCLUDE_LIST.tmp ;;
                "exclude "*) output=$EXCLUDE_LIST.tmp ;;
                *) return 1 ;;
            esac
            printf '%s\n' "$package" >> "$output" || return 1
        done
    fi
    dumpsys game 2>/dev/null | sed -n 's/.*\[Name:\([a-zA-Z0-9._-]*\) .*/\1/p' >> "$candidates" || return 1
    pm list packages > "$installed" 2>/dev/null && [ -s "$installed" ] || return 1
    awk 'NR==FNR { if (sub(/^package:/, "")) { inst[$1]=1; count++ }; next }
        ($1 in inst) { print $1 } END { if (!count) exit 1 }' "$installed" "$candidates" > "$AUTO_LIST.filtered" || return 1
    sort -u "$AUTO_LIST.filtered" > "$AUTO_LIST.tmp" || return 1
    if [ "$1" = save-games ]; then
        mv "$INCLUDE_LIST.tmp" "$INCLUDE_LIST" && mv "$EXCLUDE_LIST.tmp" "$EXCLUDE_LIST" || return 1
    fi
    mv "$AUTO_LIST.tmp" "$AUTO_LIST" || return 1
    rm -f "$candidates" "$installed" "$AUTO_LIST.filtered" "$INCLUDE_LIST.tmp" "$EXCLUDE_LIST.tmp" "$STAMP_FILE" || return 1
    # 起動時・手動・定期のいずれも、一覧の保存に成功した時刻を記録する。
    : > "$PACKAGES_STAMP" || return 1
    log_line "SYNC_GAMES: $(wc -l < "$AUTO_LIST")"
}

main() {
    mkdir -p "$CONF_DIR" && acquire_lock && prepare_boot || return 1
    # 終了済みデーモンがロック待ちの間に残した要求を破棄する。
    if [ -n "$GGD_DAEMON" ]; then
        read_value "$PID_FILE" && [ "$value" = "$GGD_DAEMON" ] || return 1
    fi
    case "$1" in
        stop-daemon) stop_daemon upgrade; return ;;
        uninstall) stop_daemon && apply_exit uninstall; return ;;
        exit) apply_exit "${2:-manual}"; return ;;
        save-config)
            cat > "$CONF_FILE.tmp" && mv "$CONF_FILE.tmp" "$CONF_FILE" && rm -f "$STAMP_FILE" || return 1
            ;;
    esac
    if needs_recovery; then apply_exit interrupted || return 1; fi
    case "$1" in
        recover) return 0 ;;
        save-games|merge-games|sync-games) sync_auto_games "$1"; return ;;
        enter|manual-enter|reload|save-config|boost-threads|status) load_config || return 1 ;;
        *) return 2 ;;
    esac
    case "$1" in
        enter)
            [ "$enabled" = 1 ] && [ -n "$2" ] && [ "$2" != manual ] || return 1
            apply_enter "$2"
            ;;
        manual-enter) apply_enter manual ;;
        boost-threads)
            read_value "$ACTIVE_FILE" && [ "$value" = "$2" ] || return 1
            if [ "$enabled" != 1 ]; then apply_exit disabled; return; fi
            : > "$PENDING_FILE" || return 1
            if [ "$thread_boost" = 1 ]; then
                boost_game_threads "$2" || return 1
            else
                restore_threads || return 1
            fi
            rm -f "$PENDING_FILE"
            ;;
        reload|save-config) reload_settings ;;
        status)
            read_value "$ACTIVE_FILE" || value=none
            echo "ACTIVE_GAME=$value"
            echo "CONFIG: enabled=$enabled cpu=$cpu_focus sysbg=$sysbg_uclamp_max vm=$vm_io_tune swap=$game_swappiness trim=$trim_cached_on_enter slab=$drop_slab_on_enter tboost=$thread_boost"
            for setting in top_lat sysbg_max rest_cpus swappiness stat_interval; do
                setting_path "$setting"
                read_value "$path" || value=""
                printf '%s=%s\n' "$setting" "$value"
            done
            select_read_ahead && read_value "$path" || value=""
            printf 'read_ahead=%s\n' "$value"
            ;;
    esac
}

main "${1:-status}" "$2"
