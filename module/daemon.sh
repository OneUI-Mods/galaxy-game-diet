#!/system/bin/sh
# Galaxy Game Diet 超軽量ゲーム自動検知デーモン
# dumpsys を連打せず /dev/cpuctl/top-app/cgroup.procs と /proc/<pid>/cmdline のみで監視する。
# 設定・ゲーム一覧をシェル変数へキャッシュし、通常待機・画面消灯時の外部コマンド起動（fork）をゼロにする。
MODDIR=${0%/*}
CONF_DIR="/data/adb/galaxy_game_diet"
CONF_FILE="$CONF_DIR/config.conf"
PID_FILE="$CONF_DIR/daemon.pid"
ACTIVE_FILE="$CONF_DIR/active_game"
AUTO_LIST="$CONF_DIR/auto_games.list"
INCLUDE_LIST="$CONF_DIR/include_games.list"
EXCLUDE_LIST="$CONF_DIR/exclude_games.list"
STAMP_FILE="$CONF_DIR/.daemon_cache_stamp"

mkdir -p "$CONF_DIR"

# 多重起動防止
if [ -f "$PID_FILE" ]; then
    old_pid=""
    IFS= read -r old_pid < "$PID_FILE" 2>/dev/null || true
    if [ -n "$old_pid" ] && kill -0 "$old_pid" 2>/dev/null; then
        exit 0
    fi
fi
printf '%s\n' "$$" > "$PID_FILE"
chmod 0644 "$PID_FILE" 2>/dev/null || true

cleanup() {
    # 新しいデーモンが既に起動していれば、その PID とスタンプを残す。
    cur_pid=""
    if [ -f "$PID_FILE" ]; then
        [ -r "$PID_FILE" ] || return 0
        IFS= read -r cur_pid < "$PID_FILE" 2>/dev/null || true
    fi
    if [ -z "$cur_pid" ] || [ "$cur_pid" = "$$" ]; then
        rm -f "$PID_FILE" "$STAMP_FILE"
    fi
}
trap cleanup EXIT
trap 'trap - EXIT; cleanup; exit 0' INT TERM

LF='
'
CR=$(printf '\r')

# 起動時にバックライトパスを 1 回だけ解決してキャッシュする
BACKLIGHT_PATHS=""
for b in /sys/class/backlight/*/brightness; do
    [ -r "$b" ] || continue
    BACKLIGHT_PATHS="${BACKLIGHT_PATHS}${b}${LF}"
done

# 設定・対象ゲーム一覧のインメモリキャッシュ
cached_enabled="1"
cached_targets="$LF"
cache_presence=""
cache_loaded="0"

strip_ws() {
    s="$1"
    s="${s%%#*}"
    while :; do
        case "$s" in
            ' '*|'	'*|"$CR"*) s="${s#?}" ;;
            *) break ;;
        esac
    done
    while :; do
        case "$s" in
            *' '|*'	'|*"$CR") s="${s%?}" ;;
            *) break ;;
        esac
    done
    STRIP_RESULT="$s"
}

reload_cache_if_needed() {
    force="$1"
    # ファイル有無の組み合わせと mtime (-nt) だけで変更を検知（0 fork）
    p_conf=0; [ -f "$CONF_FILE" ] && p_conf=1
    p_auto=0; [ -f "$AUTO_LIST" ] && p_auto=1
    p_inc=0;  [ -f "$INCLUDE_LIST" ] && p_inc=1
    p_exc=0;  [ -f "$EXCLUDE_LIST" ] && p_exc=1
    presence="$p_conf$p_auto$p_inc$p_exc"

    need_reload="$force"
    if [ "$cache_loaded" != "1" ] || [ "$presence" != "$cache_presence" ] || [ ! -f "$STAMP_FILE" ]; then
        need_reload="1"
    elif [ "$p_conf" = "1" ] && [ "$CONF_FILE" -nt "$STAMP_FILE" ]; then
        need_reload="1"
    elif [ "$p_auto" = "1" ] && [ "$AUTO_LIST" -nt "$STAMP_FILE" ]; then
        need_reload="1"
    elif [ "$p_inc" = "1" ] && [ "$INCLUDE_LIST" -nt "$STAMP_FILE" ]; then
        need_reload="1"
    elif [ "$p_exc" = "1" ] && [ "$EXCLUDE_LIST" -nt "$STAMP_FILE" ]; then
        need_reload="1"
    fi
    [ "$need_reload" = "1" ] || return 0

    # スタンプを先に更新し、読込中の更新取りこぼしを防ぐ
    printf '' > "$STAMP_FILE" 2>/dev/null || true

    cached_enabled="1"
    if [ "$p_conf" = "1" ]; then
        while IFS='=' read -r raw_k raw_v; do
            strip_ws "$raw_k"
            [ "$STRIP_RESULT" = "enabled" ] || continue
            strip_ws "$raw_v"
            [ "$STRIP_RESULT" = "0" ] && cached_enabled="0"
            break
        done < "$CONF_FILE"
    fi

    excludes="$LF"
    if [ "$p_exc" = "1" ]; then
        while IFS= read -r line; do
            strip_ws "$line"
            [ -n "$STRIP_RESULT" ] && excludes="${excludes}${STRIP_RESULT}${LF}"
        done < "$EXCLUDE_LIST"
    fi

    targets="$LF"
    if [ "$p_inc" = "1" ]; then
        while IFS= read -r line; do
            strip_ws "$line"
            pkg="$STRIP_RESULT"
            [ -n "$pkg" ] || continue
            case "$excludes" in *"$LF$pkg$LF"*) continue ;; esac
            case "$targets" in *"$LF$pkg$LF"*) continue ;; esac
            targets="${targets}${pkg}${LF}"
        done < "$INCLUDE_LIST"
    fi
    if [ "$p_auto" = "1" ]; then
        while IFS= read -r line; do
            strip_ws "$line"
            pkg="$STRIP_RESULT"
            [ -n "$pkg" ] || continue
            case "$excludes" in *"$LF$pkg$LF"*) continue ;; esac
            case "$targets" in *"$LF$pkg$LF"*) continue ;; esac
            targets="${targets}${pkg}${LF}"
        done < "$AUTO_LIST"
    fi

    cached_targets="$targets"
    cache_presence="$presence"
    cache_loaded="1"
}

is_screen_off() {
    [ -n "$BACKLIGHT_PATHS" ] || return 1
    found=0
    rest="$BACKLIGHT_PATHS"
    while [ -n "$rest" ]; do
        b="${rest%%$LF*}"
        rest="${rest#*$LF}"
        [ -r "$b" ] || continue
        found=1
        val=""
        IFS= read -r val < "$b" 2>/dev/null || continue
        val="${val%%[[:space:]]*}"
        case "$val" in
            ''|*[!0-9]*) ;;
            *)
                # 1 つでもバックライトが点灯 (>0) していれば画面オンと判定する
                [ "$val" -gt 0 ] && return 1
                ;;
        esac
    done
    [ "$found" = "1" ] && return 0
    return 1
}

detect_top_game() {
    DETECTED_GAME=""
    [ "$cached_targets" != "$LF" ] || return 1
    [ -r /dev/cpuctl/top-app/cgroup.procs ] || return 1
    while IFS= read -r pid; do
        [ -n "$pid" ] || continue
        [ -r "/proc/$pid/cmdline" ] || continue
        # toybox tr に /proc/<pid>/cmdline を直接渡すと -ESRCH で無限ループする不具合があるため、
        # シェル組み込みの read -d '' でフォーク無しに安全にプロセス名（先頭 NUL 区切り）を読み取る。
        cmd=""
        IFS= read -r -d '' cmd < "/proc/$pid/cmdline" 2>/dev/null || [ -n "$cmd" ] || continue
        # プロセス名から ":remote" 等のサフィックスを除いたパッケージ名で判定する
        pkg="${cmd%%:*}"
        case "$pkg" in
            *.*)
                case "$cached_targets" in
                    *"$LF$pkg$LF"*)
                        DETECTED_GAME="$pkg"
                        return 0
                        ;;
                esac
                ;;
        esac
    done < /dev/cpuctl/top-app/cgroup.procs
    return 1
}

miss_count=0
sync_tick=0
boost_tick=0

while true; do
    reload_cache_if_needed "0"

    if [ "$cached_enabled" = "0" ]; then
        if [ -f "$ACTIVE_FILE" ]; then
            sh "$MODDIR/apply.sh" exit disabled >/dev/null 2>&1 || true
        fi
        sleep 15
        continue
    fi

    # 画面オフ時は即座に通常設定へ戻し、長めの間隔で待機してスリープ起床を抑える
    if is_screen_off; then
        if [ -f "$ACTIVE_FILE" ]; then
            sh "$MODDIR/apply.sh" exit screen-off >/dev/null 2>&1 || true
        fi
        miss_count=0
        boost_tick=0
        sleep 20
        continue
    fi

    # 画面オン時のみ約 10 分ごとに GameManager 登録ゲーム一覧を軽量同期する
    sync_tick=$((sync_tick + 1))
    if [ "$sync_tick" -ge 200 ]; then
        sync_tick=0
        sh "$MODDIR/apply.sh" sync-games >/dev/null 2>&1 || true
        reload_cache_if_needed "1"
    fi

    if detect_top_game; then
        detected="$DETECTED_GAME"
        miss_count=0
        cur_active=""
        [ -f "$ACTIVE_FILE" ] && IFS= read -r cur_active < "$ACTIVE_FILE" 2>/dev/null || true
        if [ "$cur_active" != "$detected" ]; then
            boost_tick=0
            sh "$MODDIR/apply.sh" enter "$detected" >/dev/null 2>&1 || true
        else
            # 起動後に遅れて生成される描画スレッドも拾うため約 16 秒ごとに軽量再適用する
            boost_tick=$((boost_tick + 1))
            if [ "$boost_tick" -ge 8 ]; then
                boost_tick=0
                sh "$MODDIR/apply.sh" boost-threads "$detected" >/dev/null 2>&1 || true
            fi
        fi
        sleep 2
    else
        boost_tick=0
        if [ -f "$ACTIVE_FILE" ]; then
            cur_active=""
            IFS= read -r cur_active < "$ACTIVE_FILE" 2>/dev/null || true
            # 手動テストモード（manual）は自動終了せずユーザー操作に委ねる
            if [ "$cur_active" != "manual" ]; then
                miss_count=$((miss_count + 1))
                # 約 4 秒（2 回連続未検出）でホーム復帰と判定し誤解除を防ぐ
                if [ "$miss_count" -ge 2 ]; then
                    sh "$MODDIR/apply.sh" exit left-game >/dev/null 2>&1 || true
                    miss_count=0
                fi
                sleep 2
                continue
            fi
        fi
        sleep 3
    fi
done
