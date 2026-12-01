#!/system/bin/sh

apk="$MODPATH/oce-outflash.apk"
[ -s "$apk" ] || abort "安装包缺少 OCE 外闪修复 APK"
size=$(stat -c %s "$apk") || abort "无法读取修复 APK"
user_id=$(/system/bin/am get-current-user 2>/dev/null)
case "$user_id" in
    ''|*[!0-9]*) abort "无法确定当前 Android 用户" ;;
esac

ui_print "正在安装 OCE 外闪修复 APK"
# With a byte size and no file argument, PackageManager reads the APK from stdin.
result=$(cat "$apk" | /system/bin/cmd package install -r --user "$user_id" -S "$size" 2>&1) || {
    ui_print "$result"
    abort "修复 APK 安装失败"
}
# Remove a temporary description left by an earlier release.
ksud=/data/adb/ksu/bin/ksud
if [ -x "$ksud" ]; then
    KSU_MODULE=oce_outflash_cos17 "$ksud" module config delete --temp override.description >/dev/null 2>&1 || :
fi
ui_print "重启后，在 LSPosed 启用 OCE 外闪适配，并确认相机和设备空间作用域"
