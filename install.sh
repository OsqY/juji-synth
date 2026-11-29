#!/bin/bash
# install.sh — Build and install Juji DAW on a connected Android device (USB or Wireless ADB)
#
# Usage:
#   ./install.sh                            Build debug APK and install (auto-detects USB or wireless mDNS)
#   ./install.sh release                    Build release APK and install
#   ./install.sh --reinstall                Force reinstall (clear data first)
#   ./install.sh --connect <ip:port>        Connect to wireless ADB before installing
#   ./install.sh --pair <ip:port>           Pair wireless ADB (prompts for pairing code), then build/install
#   ./install.sh -s <serial>                Target a specific device when multiple are connected
#
# Requirements: Android device connected via USB debugging or Wireless Debugging (Android 11+).

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$SCRIPT_DIR"

APK_DIR="app/build/outputs/apk"
APP_ID="com.jujidaw.app"
BUILD_TYPE="debug"
REINSTALL=false
PAIR_TARGET=""
CONNECT_TARGET=""
TARGET_SERIAL=""

print_usage() {
    cat <<EOF
Usage: $0 [debug|release] [options]

Options:
  --reinstall              Uninstall existing app before installing (clears app data)
  -c, --connect <ip:port>  Connect to a Wireless Debugging endpoint before installing
  -p, --pair <ip:port>     Pair with a Wireless Debugging endpoint (interactive code)
  -s, --serial <serial>    Target a specific adb device serial
  -h, --help               Show this help message
EOF
}

while [ "$#" -gt 0 ]; do
    case "$1" in
        debug|release)
            BUILD_TYPE="$1"
            shift
            ;;
        --reinstall)
            REINSTALL=true
            shift
            ;;
        -c|--connect)
            if [ "$#" -lt 2 ]; then
                echo "❌ Missing <ip:port> for $1"
                exit 1
            fi
            CONNECT_TARGET="$2"
            shift 2
            ;;
        -p|--pair)
            if [ "$#" -lt 2 ]; then
                echo "❌ Missing <ip:port> for $1"
                exit 1
            fi
            PAIR_TARGET="$2"
            shift 2
            ;;
        -s|--serial)
            if [ "$#" -lt 2 ]; then
                echo "❌ Missing <serial> for $1"
                exit 1
            fi
            TARGET_SERIAL="$2"
            shift 2
            ;;
        -h|--help)
            print_usage
            exit 0
            ;;
        *)
            echo "❌ Unknown argument: $1"
            print_usage
            exit 1
            ;;
    esac
done

if [ -n "$PAIR_TARGET" ]; then
    echo "🔐 Pairing with wireless device at $PAIR_TARGET..."
    adb pair "$PAIR_TARGET"
fi

if [ -n "$CONNECT_TARGET" ]; then
    echo "📡 Connecting to wireless device at $CONNECT_TARGET..."
    adb connect "$CONNECT_TARGET" || true
fi

echo "🔨 Building $BUILD_TYPE APK..."
./gradlew "assemble${BUILD_TYPE^}"

APK_PATH="$APK_DIR/$BUILD_TYPE/app-${BUILD_TYPE}.apk"

if [ ! -f "$APK_PATH" ]; then
    echo "❌ APK not found at $APK_PATH"
    exit 1
fi

get_ready_devices() {
    adb devices | awk 'NR > 1 && $2 == "device" {print $1}'
}

echo "📱 Checking for connected device..."
mapfile -t READY_DEVICES < <(get_ready_devices)

if [ "${#READY_DEVICES[@]}" -eq 0 ] && [ -z "$CONNECT_TARGET" ]; then
    MDNS_TARGET="$(adb mdns services 2>/dev/null | awk '$2 == "_adb-tls-connect._tcp" {print $3; exit}')"
    if [ -n "$MDNS_TARGET" ]; then
        echo "📡 Found wireless ADB mDNS service at $MDNS_TARGET; attempting adb connect..."
        adb connect "$MDNS_TARGET" >/dev/null 2>&1 || true
        mapfile -t READY_DEVICES < <(get_ready_devices)
    fi
fi

if [ "${#READY_DEVICES[@]}" -eq 0 ]; then
    echo "❌ No Android device detected via USB or Wireless ADB."
    echo ""
    echo "   USB Debugging:"
    echo "   1. Settings → About → Tap 'Build Number' 7×"
    echo "   2. Settings → Developer Options → Enable USB Debugging"
    echo "   3. Connect via USB and accept the debugging prompt"
    echo ""
    echo "   Wireless Debugging (Android 11+):"
    echo "   1. Settings → Developer Options → Enable Wireless Debugging"
    echo "   2. First time: ./install.sh --pair <ip>:<pair_port> -c <ip>:<connect_port>"
    echo "   3. Already paired: ./install.sh --connect <ip>:<connect_port>"
    exit 1
fi

if [ -n "$TARGET_SERIAL" ]; then
    FOUND=false
    for dev in "${READY_DEVICES[@]}"; do
        if [ "$dev" = "$TARGET_SERIAL" ]; then
            FOUND=true
            break
        fi
    done
    if [ "$FOUND" = false ]; then
        echo "❌ Requested device '$TARGET_SERIAL' is not connected/ready."
        adb devices -l
        exit 1
    fi
elif [ "${#READY_DEVICES[@]}" -gt 1 ]; then
    echo "❌ Multiple devices connected (${#READY_DEVICES[@]}). Specify one with -s <serial>:"
    adb devices -l
    exit 1
else
    TARGET_SERIAL="${READY_DEVICES[0]}"
fi

echo "📱 Using device: $TARGET_SERIAL"

if [ "$REINSTALL" = true ]; then
    echo "🗑️  Uninstalling previous version..."
    adb -s "$TARGET_SERIAL" uninstall "$APP_ID" 2>/dev/null || true
fi

echo "📲 Installing Juji DAW..."
adb -s "$TARGET_SERIAL" install -r "$APK_PATH"

echo ""
echo "✅ Juji DAW installed successfully on $TARGET_SERIAL!"
echo ""
echo "   Launch the app from your app drawer (icon: 'Juji DAW')"
echo "   or run: adb -s $TARGET_SERIAL shell monkey -p $APP_ID 1"
echo ""
echo "📋 To view logcat: adb -s $TARGET_SERIAL logcat -s JujiDaw"
