#!/system/bin/sh
# 起動完了後に自動ゲーム一覧を同期し、軽量検知デーモンを開始する
MODDIR=${0%/*}
i=0
while [ "$(getprop sys.boot_completed)" != "1" ] && [ "$i" -lt 120 ]; do
    sleep 1
    i=$((i + 1))
done
sleep 10
sh "$MODDIR/apply.sh" sync-games >/dev/null 2>&1 || true
nohup sh "$MODDIR/daemon.sh" >/dev/null 2>&1 &
