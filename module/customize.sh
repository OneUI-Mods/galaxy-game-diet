#!/system/bin/sh
# KernelSU / Magisk インストール時の確認と実行権限設定を行う
MOD_VER=$(awk -F= '/^version=/{print $2; exit}' "$MODPATH/module.prop" 2>/dev/null)
ui_print "- Galaxy Game Diet (${MOD_VER:-v1.0.0})"
MODEL=$(getprop ro.product.model)
SDK=$(getprop ro.build.version.sdk)
ui_print "- Device: $MODEL (API $SDK)"

mkdir -p /data/adb/galaxy_game_diet
chmod 0755 /data/adb/galaxy_game_diet

set_perm_recursive "$MODPATH" 0 0 0755 0644
set_perm "$MODPATH/apply.sh" 0 0 0755
set_perm "$MODPATH/daemon.sh" 0 0 0755
set_perm "$MODPATH/service.sh" 0 0 0755
set_perm "$MODPATH/action.sh" 0 0 0755
set_perm "$MODPATH/uninstall.sh" 0 0 0755

ui_print "- インストール完了（Galaxy Game Diet アプリから対象ゲーム・個別設定を管理できます）"
