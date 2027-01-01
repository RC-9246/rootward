# Sourced by both editions after the build's private temporary directory exists.
# aapt2 rewrites the application ID and expands relative component classes.
# Keep the original Java, AIDL and resource namespaces in both flavors.
resource_dir="$source_dir/res"
manifest_options=(--manifest "$source_dir/AndroidManifest.xml")
if [[ "${1:-}" == --preview ]]; then
    case "$2" in
        acc) app_id=io.local.accpanel.preview; edition=ACC ;;
        shizuku) app_id=io.local.rootward.shizuku.preview; edition=Shizuku ;;
        *) exit 2 ;;
    esac
    sed -e 's/android:authorities="io.local.rootward.shizuku\./android:authorities="io.local.rootward.shizuku.preview./g' \
        -e 's/android:versionName="\([^"]*\)"/android:versionName="\1-preview"/g' \
        "$source_dir/AndroidManifest.xml" >"$stage/AndroidManifest.xml"
    manifest_options=(--manifest "$stage/AndroidManifest.xml" --rename-manifest-package "$app_id")
    resource_dir="$stage/res"
    cp -R "$source_dir/res" "$resource_dir"
    for lang in values values-zh; do
        label="Rootward $edition Preview"
        suffix="Preview"
        if [[ "$lang" == values-zh ]]; then label="归根 $edition 预览"; suffix="预览"; fi
        for file in "$source_dir/res/$lang/"*.xml; do
            sed -E -e "s|(<string name=\"app_name\">)[^<]*|\\1$label|" \
                -e "s|(<string name=\"widget_[a-z]+\">[^<]*)|\\1 · $suffix|" \
                "$file" >"$resource_dir/$lang/${file##*/}"
        done
    done
fi
