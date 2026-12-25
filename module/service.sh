#!/system/bin/sh
# 起動時と管理アプリからの再試行で同じ起動確認を使う。
MODDIR=${0%/*}
. "$MODDIR/common.sh" || exit 1
if [ "$1" != restart ]; then
    retries=0
    while [ "$(getprop sys.boot_completed)" != 1 ] && [ "$retries" -lt 120 ]; do
        sleep 1
        retries=$((retries + 1))
    done
    sleep 10
fi

# 前回起動の状態を破棄し、同一ブート内の中断なら復元を試みる。失敗時も監視側で再試行する。
if sh "$MODDIR/apply.sh" recover; then
    sh "$MODDIR/apply.sh" sync-games >/dev/null 2>&1 || true
fi
nohup sh "$MODDIR/daemon.sh" </dev/null >/dev/null 2>&1 &
retries=0
while [ "$retries" -lt 30 ]; do
    if daemon_running; then exit 0; fi
    sleep 0.1
    retries=$((retries + 1))
done
echo GGD_DAEMON_FAILED >&2
exit 1
