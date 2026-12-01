#!/system/bin/sh

MODDIR=${0%/*}
worker=/data/adb/boot-completed.d/oce_outflash_cos17-uninstall.sh

# Module removal runs before Android accepts package uninstall requests.
mkdir -p "${worker%/*}" || exit 1
tmp=$(mktemp /data/adb/.oce_outflash_cos17-uninstall.XXXXXX) || exit 1
if ! cat "$MODDIR/remove-companion.sh" > "$tmp" ||
    ! chmod 0700 "$tmp" || ! mv -f "$tmp" "$worker"; then
    rm -f "$tmp"
    exit 1
fi
