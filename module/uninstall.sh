#!/system/bin/sh
# アンインストール時にデーモンを停止し、変更したパラメータを標準へ復元する
MODDIR=${0%/*}
CONF_DIR="/data/adb/galaxy_game_diet"
if [ -f "$CONF_DIR/daemon.pid" ]; then
    pid=$(cat "$CONF_DIR/daemon.pid" 2>/dev/null)
    [ -n "$pid" ] && kill "$pid" 2>/dev/null || true
    rm -f "$CONF_DIR/daemon.pid"
fi
if [ -f "$MODDIR/apply.sh" ]; then
    sh "$MODDIR/apply.sh" exit uninstall >/dev/null 2>&1 || true
fi
