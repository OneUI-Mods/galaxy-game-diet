#!/system/bin/sh
# 起動判定と同じロック内でデーモンを停止し、復元失敗時は記録を残す。
MODDIR=${0%/*}
exec sh "$MODDIR/apply.sh" uninstall
