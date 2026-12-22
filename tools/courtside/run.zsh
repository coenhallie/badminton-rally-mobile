#!/bin/zsh
# Install the authenticated coach UI and its Preview shortcut on an iOS simulator.
set -eu
export DEVELOPER_DIR="${DEVELOPER_DIR:-/Applications/Xcode.app/Contents/Developer}"
cd "$0:A:h/../.."
device="${1:?Pass the iOS simulator UDID}"
work="${PREVIEW_BUILD_DIR:-$(mktemp -d /private/tmp/volleya-courtside.XXXXXX)}"
app=iosApp/build/DerivedData/Build/Products/Debug-iphonesimulator/iosApp.app
xcrun simctl bootstatus "$device" -b
mkdir -p "$work/Site" "$work/Assets.xcassets"
cp tools/courtside/{Preview.swift,project.yml} "$work/"
cp -R iosApp/Assets.xcassets/{Contents.json,AppIcon.appiconset} "$work/Assets.xcassets/"
# The portable example is optional. The roster always comes from the signed-in app.
if [[ -f output/Volleya-Courtside.html ]]; then
    cp output/Volleya-Courtside.html "$work/Site/index.html"
fi
(
    cd "$work"
    xcodegen generate
    xcodebuild -quiet -project VolleyaPreview.xcodeproj -scheme VolleyaPreview -configuration Debug \
        -destination "platform=iOS Simulator,id=$device" -derivedDataPath "$work/build" build
)

# Only this simulator build registers the fixed shortcut destination.
cp iosApp/Sources/Info.plist "$work/Courtside.plist"
plutil -insert VolleyaCourtside -bool true "$work/Courtside.plist"
plutil -insert CFBundleURLTypes -json '[{"CFBundleURLName":"Volleya coach preview","CFBundleURLSchemes":["volleya-courtside"]}]' "$work/Courtside.plist"
xcodebuild -quiet -project iosApp/iosApp.xcodeproj -scheme iosApp -configuration Debug \
    -derivedDataPath "$PWD/iosApp/build/DerivedData" -destination "platform=iOS Simulator,id=$device" \
    -disableAutomaticPackageResolution INFOPLIST_FILE="$work/Courtside.plist" build
xcrun simctl install "$device" "$app"
xcrun simctl install "$device" "$work/build/Build/Products/Debug-iphonesimulator/VolleyaPreview.app"
xcrun simctl launch --terminate-running-process "$device" com.badmintontracker.courtside.preview
