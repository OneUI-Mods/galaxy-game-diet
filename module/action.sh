#!/system/bin/sh
# KernelSU マネージャーのアクションボタンから状態表示とゲーム一覧同期を実行する
MODDIR=${0%/*}
sh "$MODDIR/apply.sh" sync-games
sh "$MODDIR/apply.sh" status
if [ -f "$MODDIR/last_event.log" ]; then
    tail -n 10 "$MODDIR/last_event.log"
fi
