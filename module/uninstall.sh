#!/system/bin/sh
# アンインストール時にデーモンを停止し、変更したパラメータを標準へ復元する
MODDIR=${0%/*}
CONF_DIR="/data/adb/galaxy_game_diet"
PID_FILE="$CONF_DIR/daemon.pid"
STAMP_FILE="$CONF_DIR/.daemon_cache_stamp"

# PID が再利用されていても無関係なプロセスを停止しない。
is_daemon_pid() {
    case "$1" in ''|0*|1|*[!0-9]*) return 1 ;; esac
    [ -r "/proc/$1/cmdline" ] || return 1
    {
        IFS= read -r -d '' cmd && IFS= read -r -d '' script
    } 2>/dev/null < "/proc/$1/cmdline" || return 1
    case "$cmd" in sh|*/sh) ;; *) return 1 ;; esac
    [ "$script" = "$MODDIR/daemon.sh" ] ||
        [ "$script" = "/data/adb/modules/galaxy_game_diet/daemon.sh" ] ||
        [ "$script" = "/data/adb/modules_update/galaxy_game_diet/daemon.sh" ]
}

pid=""
if [ -f "$PID_FILE" ]; then
    IFS= read -r pid < "$PID_FILE" 2>/dev/null || true
fi
if is_daemon_pid "$pid"; then
    kill "$pid" 2>/dev/null || true
    i=0
    while [ "$i" -lt 20 ] && is_daemon_pid "$pid"; do
        sleep 0.1 2>/dev/null || sleep 1
        i=$((i + 1))
    done

    # 旧版は TERM で PID ファイルだけを削除して動き続けるため、同じ PID を再確認する。
    if is_daemon_pid "$pid"; then
        kill -9 "$pid" 2>/dev/null || true
        i=0
        while [ "$i" -lt 5 ] && is_daemon_pid "$pid"; do
            sleep 0.1 2>/dev/null || sleep 1
            i=$((i + 1))
        done
    fi
fi
rm -f "$PID_FILE" "$STAMP_FILE"

if [ -f "$MODDIR/apply.sh" ]; then
    sh "$MODDIR/apply.sh" exit uninstall >/dev/null 2>&1 || true
fi
