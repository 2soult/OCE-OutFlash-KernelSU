#!/system/bin/sh

MODDIR=${0%/*}
table="$MODDIR/supported-versions.txt"
user_id=$(/system/bin/cmd activity get-current-user 2>/dev/null)

installed_code() {
    target="package:$1"
    while IFS= read -r line; do
        case "$line" in
            "$target versionCode:"*)
                code=${line#"$target versionCode:"}
                code=${code%% *}
                case "$code" in
                    ''|*[!0-9]*) printf 'error' ;;
                    *) printf '%s' "$code" ;;
                esac
                return
                ;;
            "$target"|"$target "*) printf 'error'; return ;;
        esac
    done
}

installed_version() {
    target="Package [$1] ("
    correct_code=
    active=
    while IFS= read -r line; do
        line=${line#"${line%%[![:space:]]*}"}
        line=${line%"${CR}"}
        case "$line" in
            "Hidden system packages:"*) return ;;
            "$target"*) active=1; correct_code= ;;
            "Package ["*) active=; correct_code= ;;
            versionCode=*)
                code=${line#versionCode=}
                [ -n "$active" ] && [ "${code%% *}" = "$2" ] && correct_code=1
                ;;
            versionName=*)
                if [ -n "$active" ] && [ -n "$correct_code" ]; then
                    name=${line#versionName=}
                    [ "$name" = null ] || printf '%s' "$name"
                    return
                fi
                ;;
        esac
    done
}

CR=$(printf '\r')
app_status() {
    app=$1
    package_name=
    while IFS='|' read -r app_id candidate rest; do
        if [ "$app_id" = "$app" ]; then
            package_name=$candidate
            break
        fi
    done < "$table"
    case "$user_id" in
        ''|*[!0-9]*) printf '%s||error\n' "$app"; return ;;
    esac
    if [ -z "$package_name" ] ||
        ! packages=$(/system/bin/cmd package list packages --user "$user_id" --show-versioncode "$package_name" 2>/dev/null); then
        printf '%s||error\n' "$app"
        return
    fi
    code=$(installed_code "$package_name" <<EOF
$packages
EOF
)
    case "$code" in
        '') printf '%s||missing\n' "$app"; return ;;
        error) printf '%s||error\n' "$app"; return ;;
    esac

    if ! metadata=$(/system/bin/dumpsys -t 3 package "$package_name" 2>/dev/null); then
        printf '%s||error\n' "$app"
        return
    fi
    version=$(installed_version "$package_name" "$code" <<EOF
$metadata
EOF
)
    if [ -z "$version" ]; then
        printf '%s||error\n' "$app"
        return
    fi
    state=unsupported
    while IFS= read -r supported; do
        if [ "$supported" = "$app|$package_name|$version|$code" ]; then
            state=supported
            break
        fi
    done < "$table"
    printf '%s|%s|%s\n' "$app" "$version" "$state"
}

app_status camera
app_status devices
