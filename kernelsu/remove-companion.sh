#!/system/bin/sh

module=oce_outflash_cos17
package=com.oce.outflash.cos17
worker=/data/adb/boot-completed.d/oce_outflash_cos17-uninstall.sh

module_present() {
    [ -f "/data/adb/modules/$module/module.prop" ] ||
        [ -f "/data/adb/modules_update/$module/module.prop" ]
}

# Reinstalling the module cancels any previously scheduled removal.
if module_present; then
    rm -f "$worker"
    exit
fi

[ "$(/system/bin/getprop sys.boot_completed)" = 1 ] || exit 1
installed=$(/system/bin/cmd package list packages --user all "$package") || exit 1
if printf '%s\n' "$installed" | grep -Fxq "package:$package"; then
    if ! module_present; then
        /system/bin/cmd package uninstall --user all "$package" || exit 1
    fi
fi
rm -f "$worker"
