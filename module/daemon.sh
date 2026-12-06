#!/system/bin/sh
# Galaxy Game Diet 超軽量ゲーム自動検知デーモン
# dumpsys を連打せず /dev/cpuctl/top-app/cgroup.procs と /proc/<pid>/cmdline のみで監視する。
MODDIR=${0%/*}
CONF_DIR="/data/adb/galaxy_game_diet"
CONF_FILE="$CONF_DIR/config.conf"
PID_FILE="$CONF_DIR/daemon.pid"
ACTIVE_FILE="$CONF_DIR/active_game"
AUTO_LIST="$CONF_DIR/auto_games.list"
INCLUDE_LIST="$CONF_DIR/include_games.list"
EXCLUDE_LIST="$CONF_DIR/exclude_games.list"

mkdir -p "$CONF_DIR"

# 多重起動防止
if [ -f "$PID_FILE" ]; then
    old_pid=$(cat "$PID_FILE" 2>/dev/null)
    if [ -n "$old_pid" ] && kill -0 "$old_pid" 2>/dev/null; then
        exit 0
    fi
fi
echo $$ > "$PID_FILE"
chmod 0644 "$PID_FILE" 2>/dev/null || true

cleanup() {
    rm -f "$PID_FILE"
}
trap cleanup EXIT INT TERM

is_enabled() {
    if [ -f "$CONF_FILE" ]; then
        val=$(awk -F= '/^[[:space:]]*enabled[[:space:]]*=/{gsub(/[[:space:]\r#].*/,"",$2); print $2; exit}' "$CONF_FILE" 2>/dev/null)
        [ "$val" = "0" ] && return 1
    fi
    return 0
}

is_screen_off() {
    found=0
    for b in /sys/class/backlight/*/brightness; do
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

is_target_game() {
    pkg="$1"
    [ -z "$pkg" ] && return 1
    if [ -f "$EXCLUDE_LIST" ] && grep -Fxq "$pkg" "$EXCLUDE_LIST" 2>/dev/null; then
        return 1
    fi
    if [ -f "$INCLUDE_LIST" ] && grep -Fxq "$pkg" "$INCLUDE_LIST" 2>/dev/null; then
        return 0
    fi
    if [ -f "$AUTO_LIST" ] && grep -Fxq "$pkg" "$AUTO_LIST" 2>/dev/null; then
        return 0
    fi
    return 1
}

detect_top_game() {
    [ -r /dev/cpuctl/top-app/cgroup.procs ] || return 1
    while read -r pid; do
        [ -n "$pid" ] || continue
        [ -r "/proc/$pid/cmdline" ] || continue
        # toybox tr に /proc/<pid>/cmdline を直接渡すと、プロセス消滅時の -ESRCH で無限ループする不具合があるため、
        # シェル組み込みの read -d '' でフォーク無しに安全にプロセス名（先頭 NUL 区切り）を読み取る。
        cmd=""
        IFS= read -r -d '' cmd < "/proc/$pid/cmdline" 2>/dev/null || [ -n "$cmd" ] || continue
        # プロセス名から ":remote" 等のサフィックスを除いたパッケージ名で判定する
        pkg="${cmd%%:*}"
        case "$pkg" in
            *.*)
                if is_target_game "$pkg"; then
                    echo "$pkg"
                    return 0
                fi
                ;;
        esac
    done < /dev/cpuctl/top-app/cgroup.procs
    return 1
}

miss_count=0
sync_tick=0
boost_tick=0

while true; do
    if ! is_enabled; then
        if [ -f "$ACTIVE_FILE" ]; then
            sh "$MODDIR/apply.sh" exit disabled >/dev/null 2>&1 || true
        fi
        sleep 4
        continue
    fi

    # 画面オフ時は即座に通常設定へ戻してスリープ消費を抑える
    if is_screen_off; then
        if [ -f "$ACTIVE_FILE" ]; then
            sh "$MODDIR/apply.sh" exit screen-off >/dev/null 2>&1 || true
        fi
        miss_count=0
        boost_tick=0
        sleep 5
        continue
    fi

    # 約 10 分ごとに GameManager 登録ゲーム一覧を軽量同期する
    sync_tick=$((sync_tick + 1))
    if [ "$sync_tick" -ge 300 ]; then
        sync_tick=0
        sh "$MODDIR/apply.sh" sync-games >/dev/null 2>&1 || true
    fi

    detected=$(detect_top_game)
    if [ -n "$detected" ]; then
        miss_count=0
        cur_active=$(cat "$ACTIVE_FILE" 2>/dev/null)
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
    else
        boost_tick=0
        if [ -f "$ACTIVE_FILE" ]; then
            cur_active=$(cat "$ACTIVE_FILE" 2>/dev/null)
            # 手動テストモード（manual）は自動終了せずユーザー操作に委ねる
            if [ "$cur_active" != "manual" ]; then
                miss_count=$((miss_count + 1))
                # 約 4 秒（2 回連続未検出）でホーム復帰と判定し誤解除を防ぐ
                if [ "$miss_count" -ge 2 ]; then
                    sh "$MODDIR/apply.sh" exit left-game >/dev/null 2>&1 || true
                    miss_count=0
                fi
            fi
        fi
    fi

    sleep 2
done
