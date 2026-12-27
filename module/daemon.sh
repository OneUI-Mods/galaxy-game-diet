#!/system/bin/sh
# 設定とゲーム一覧をキャッシュし、通常のポーリングで外部の解析コマンドを使わない。
MODDIR=${0%/*}
. "$MODDIR/common.sh" || exit 1
TOP_APP_PROCS=/dev/cpuctl/top-app/cgroup.procs
PACKAGES_XML=${PACKAGES_XML:-/data/system/packages.xml}
targets_stamp=0

cleanup() {
    trap - 0 INT TERM HUP
    if [ -n "$lock_owner" ] || acquire_lock 0; then
        if read_value "$PID_FILE" && [ "$value" = "$GGD_DAEMON" ]; then
            rm -f "$PID_FILE" "$STAMP_FILE"
        fi
        release_lock
    fi
}

register_daemon() {
    mkdir -p "$CONF_DIR" && acquire_lock && prepare_boot || exit 1
    if daemon_running; then exit 0; fi
    GGD_DAEMON="$$ $self_start"
    export GGD_DAEMON
    printf '%s\n' "$GGD_DAEMON" > "$PID_FILE.tmp" && mv "$PID_FILE.tmp" "$PID_FILE" || exit 1
    daemon_registered=1
    trap 'cleanup' 0
    trap 'exit 0' INT TERM HUP
    release_lock
}

load_targets() {
    excludes=$LF
    if [ -f "$EXCLUDE_LIST" ]; then
        while IFS= read -r line || [ -n "$line" ]; do
            strip_ws "$line"
            if [ -n "$stripped" ]; then excludes="$excludes$stripped$LF"; fi
        done < "$EXCLUDE_LIST" || return 1
    fi
    targets=$LF
    for list in "$INCLUDE_LIST" "$AUTO_LIST"; do
        [ -f "$list" ] || continue
        while IFS= read -r line || [ -n "$line" ]; do
            strip_ws "$line"
            [ -n "$stripped" ] || continue
            case "$excludes$targets" in *"$LF$stripped$LF"*) continue ;; esac
            targets="$targets$stripped$LF"
        done < "$list" || return 1
    done
    cached_targets=$targets
}

clear_top_cache() {
    cached_top_pids=""
    cached_top_game=""
    cached_top_targets_stamp=""
}

reload_cache_if_needed() {
    presence=""
    changed=0
    for file in "$CONF_FILE" "$AUTO_LIST" "$INCLUDE_LIST" "$EXCLUDE_LIST"; do
        if [ -f "$file" ]; then
            presence="${presence}1"
            if [ "$file" -nt "$STAMP_FILE" ]; then changed=1; fi
        else
            presence="${presence}0"
        fi
    done
    if [ "$presence" = "$cache_presence" ] && [ -f "$STAMP_FILE" ] && [ "$changed" = 0 ]; then
        return 0
    fi

    # 複数の一覧を置換している途中の組み合わせをキャッシュしない。
    acquire_lock 0 || return 1
    cache_presence=""
    if : > "$STAMP_FILE" && load_config && load_targets; then
        cached_enabled=$enabled
        cached_thread_boost=$thread_boost
        cache_presence=$presence
        targets_stamp=$((targets_stamp + 1))
        clear_top_cache
    fi
    release_lock
    [ -n "$cache_presence" ]
}

is_screen_off() {
    found=0
    rest=$BACKLIGHT_PATHS
    while [ -n "$rest" ]; do
        brightness=${rest%%"$LF"*}
        rest=${rest#*"$LF"}
        read_value "$brightness" && is_number "$value" || return 1
        found=1
        case "$value" in *[!0]*) return 1 ;; esac
    done
    [ "$found" = 1 ]
}

detect_top_game() {
    DETECTED_GAME=""
    [ "$cached_targets" != "$LF" ] || return 1

    # 順序も含めて全行を保存し、対象一覧と PID 列が同じなら未検出も再利用する。
    raw_pids=""
    while IFS= read -r pid || [ -n "$pid" ]; do
        raw_pids="$raw_pids$pid$LF"
    done < "$TOP_APP_PROCS" || { clear_top_cache; return 1; }
    if [ "$cached_top_targets_stamp" = "$targets_stamp" ] && [ "$cached_top_pids" = "$raw_pids" ]; then
        [ -n "$cached_top_game" ] || return 1
        DETECTED_GAME=$cached_top_game
        return 0
    fi

    cached_top_pids=$raw_pids
    cached_top_targets_stamp=$targets_stamp
    cached_top_game=""
    for pid in $raw_pids; do
        is_number "$pid" && read_value "$PROC_DIR/$pid/cmdline" || continue
        # アプリのプロセス名からサービスの接尾辞を除く。
        package=${value%%:*}
        case "$cached_targets" in
            *"$LF$package$LF"*) cached_top_game=$package; DETECTED_GAME=$package; return 0 ;;
        esac
    done
    return 1
}

apply_command() {
    sh "$MODDIR/apply.sh" "$@" >/dev/null 2>&1
}

sync_games_if_needed() {
    # パッケージ情報を読めない端末では定期同期を続ける。
    if [ -f "$PACKAGES_XML" ] && [ -r "$PACKAGES_XML" ] && [ -f "$PACKAGES_STAMP" ] &&
        [ ! "$PACKAGES_XML" -nt "$PACKAGES_STAMP" ]; then
        return 0
    fi
    apply_command sync-games && reload_cache_if_needed
}

monitor() {
    BACKLIGHT_PATHS=""
    for brightness in /sys/class/backlight/*/brightness; do
        [ -r "$brightness" ] || continue
        BACKLIGHT_PATHS="$BACKLIGHT_PATHS$brightness$LF"
    done
    cache_presence=""
    previous_active=""
    miss_count=0
    sync_tick=0
    boost_tick=0
    while read_value "$PID_FILE" && [ "$value" = "$GGD_DAEMON" ]; do
        # 復元が完了するまで新しいゲームの適用には進まない。
        if needs_recovery; then
            apply_command recover || { sleep 3; continue; }
        fi
        reload_cache_if_needed || { sleep 2; continue; }
        active=""
        if read_value "$ACTIVE_FILE"; then active=$value; fi
        if [ "$active" != "$previous_active" ]; then
            clear_top_cache
            previous_active=$active
            miss_count=0
            boost_tick=0
        fi
        if [ "$cached_enabled" = 0 ] && [ "$active" != manual ]; then
            if [ -n "$active" ]; then apply_command exit disabled; fi
            sleep 15
            continue
        fi
        if is_screen_off; then
            if [ -n "$active" ]; then apply_command exit screen-off; fi
            clear_top_cache
            miss_count=0
            boost_tick=0
            sleep 30
            continue
        fi
        if [ "$cached_enabled" = 0 ]; then sleep 3; continue; fi

        # 外部から直接設定が変更された場合も、優先度を戻す。
        if [ "$cached_thread_boost" = 0 ] && [ -n "$active" ]; then
            set -- "$CONF_DIR"/nice.*
            if [ -f "$1" ]; then apply_command reload || { sleep 3; continue; }; fi
        fi
        sync_tick=$((sync_tick + 1))
        # 通常待機時は約 60 分ごとにパッケージの更新を確認する。
        if [ "$sync_tick" -ge 720 ]; then
            sync_tick=0
            sync_games_if_needed || { sleep 2; continue; }
        fi
        if detect_top_game; then
            miss_count=0
            if [ "$active" != "$DETECTED_GAME" ]; then
                boost_tick=0
                apply_command enter "$DETECTED_GAME"
            elif [ "$cached_thread_boost" = 1 ]; then
                # 起動後に生成された描画スレッドを約16秒ごとに拾う。
                boost_tick=$((boost_tick + 1))
                if [ "$boost_tick" -ge 8 ]; then
                    boost_tick=0
                    apply_command boost-threads "$DETECTED_GAME"
                fi
            fi
            sleep 2
        else
            boost_tick=0
            if [ -n "$active" ] && [ "$active" != manual ]; then
                miss_count=$((miss_count + 1))
                if [ "$miss_count" -ge 2 ]; then
                    apply_command exit left-game
                    miss_count=0
                fi
                sleep 2
            else
                sleep 5
            fi
        fi
    done
}

register_daemon
monitor
