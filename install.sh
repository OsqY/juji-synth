#!/bin/bash
# install.sh — Build and install Juji DAW on a connected Android device (USB or Wireless ADB)
#
# Usage:
#   ./install.sh                            Build debug APK and install (auto-detects USB or wireless mDNS)
#   ./install.sh 192.168.18.8:44241         Build debug APK and install over Wireless ADB endpoint
#   ./install.sh release                    Build release APK and install
#   ./install.sh --reinstall                Force reinstall (clear data first)
#   ./install.sh --connect <ip:port>        Connect to wireless ADB before installing
#   ./install.sh --pair <ip:port>           Pair wireless ADB (prompts for pairing code), then build/install
#   ./install.sh --wireless                 Prompt interactively for wireless IP:port if auto-discovery finds none
#   ./install.sh --skip-build               Install existing built APK without running Gradle first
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
WIRELESS_PROMPT=false
SKIP_BUILD=false

print_usage() {
    cat <<EOF
Usage: $0 [debug|release] [<ip:port>] [options]

Options:
  --reinstall              Uninstall existing app before installing (clears app data)
  -c, --connect <ip:port>  Connect to a Wireless Debugging endpoint before installing
  -p, --pair <ip:port>     Pair with a Wireless Debugging endpoint (interactive code)
  -w, --wireless           Prompt interactively for Wireless Debugging <ip:port> if needed
  -s, --serial <serial>    Target a specific adb device serial
  --skip-build, --no-build Install existing APK without running Gradle
  -h, --help               Show this help message
EOF
}

resolve_adb() {
    if command -v adb >/dev/null 2>&1; then
        command -v adb
        return 0
    fi
    for candidate in \
        "${ANDROID_HOME:-}/platform-tools/adb" \
        "${ANDROID_SDK_ROOT:-}/platform-tools/adb" \
        "$HOME/Android/Sdk/platform-tools/adb"
    do
        if [ -n "$candidate" ] && [ -x "$candidate" ]; then
            echo "$candidate"
            return 0
        fi
    done
    return 1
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
        -w|--wireless)
            WIRELESS_PROMPT=true
            shift
            ;;
        -s|--serial)
            if [ "$#" -lt 2 ]; then
                echo "❌ Missing <serial> for $1"
                exit 1
            fi
            TARGET_SERIAL="$2"
            shift 2
            ;;
        --skip-build|--no-build)
            SKIP_BUILD=true
            shift
            ;;
        -h|--help)
            print_usage
            exit 0
            ;;
        *)
            if [[ "$1" =~ ^[^[:space:]]+:[0-9]+$ ]] && [ -z "$CONNECT_TARGET" ]; then
                CONNECT_TARGET="$1"
                shift
            else
                echo "❌ Unknown argument: $1"
                print_usage
                exit 1
            fi
            ;;
    esac
done

ADB="$(resolve_adb)" || {
    echo "❌ 'adb' binary not found in PATH or Android SDK locations."
    exit 1
}

# Warm up ADB daemon (and mDNS discovery) early while pairing / building.
"$ADB" start-server >/dev/null 2>&1 || true

if [ -n "$PAIR_TARGET" ]; then
    echo "🔐 Pairing with wireless device at $PAIR_TARGET..."
    "$ADB" pair "$PAIR_TARGET"
fi

APK_PATH="$APK_DIR/$BUILD_TYPE/app-${BUILD_TYPE}.apk"
if [ "$SKIP_BUILD" = false ]; then
    echo "🔨 Building $BUILD_TYPE APK..."
    ./gradlew "assemble${BUILD_TYPE^}"
else
    echo "⏭️  Skipping Gradle build (--skip-build); using $APK_PATH"
fi

if [ ! -f "$APK_PATH" ]; then
    echo "❌ APK not found at $APK_PATH"
    exit 1
fi

get_ready_devices() {
    "$ADB" devices | awk 'NR > 1 && $2 == "device" {print $1}'
}

attempt_wireless_connect() {
    local target="$1"
    echo "📡 Connecting to wireless device at $target..."
    "$ADB" connect "$target" || true
}

discover_mdns_target() {
    ("$ADB" mdns services 2>/dev/null | awk '$2 ~ /^_adb-tls-connect\._tcp\.?$/ {print $3; exit}') || true
}

echo "📱 Checking for connected device..."

if [ -n "$CONNECT_TARGET" ]; then
    attempt_wireless_connect "$CONNECT_TARGET"
fi

mapfile -t READY_DEVICES < <(get_ready_devices)

# If user explicitly requested a wireless endpoint, require it to become ready instead of falling back.
if [ -n "$CONNECT_TARGET" ] && [ -z "$TARGET_SERIAL" ]; then
    MATCHED_CONNECT=false
    for dev in "${READY_DEVICES[@]}"; do
        if [ "$dev" = "$CONNECT_TARGET" ]; then
            TARGET_SERIAL="$CONNECT_TARGET"
            MATCHED_CONNECT=true
            break
        fi
    done
    if [ "$MATCHED_CONNECT" = false ]; then
        echo "❌ Requested wireless target '$CONNECT_TARGET' did not connect or is not ready."
        "$ADB" devices -l
        exit 1
    fi
fi

if [ "${#READY_DEVICES[@]}" -eq 0 ] && [ -z "$CONNECT_TARGET" ]; then
    MDNS_TARGET="$(discover_mdns_target)"
    if [ -z "$MDNS_TARGET" ]; then
        sleep 1
        MDNS_TARGET="$(discover_mdns_target)"
    fi
    if [ -n "$MDNS_TARGET" ]; then
        echo "📡 Found wireless ADB mDNS service at $MDNS_TARGET"
        attempt_wireless_connect "$MDNS_TARGET"
        mapfile -t READY_DEVICES < <(get_ready_devices)
    fi
fi

if [ "${#READY_DEVICES[@]}" -eq 0 ] && [ "$WIRELESS_PROMPT" = true ] && [ -t 0 ]; then
    echo "📡 No device auto-detected. Enter Wireless Debugging IP:port (from Developer Options → Wireless Debugging):"
    read -r -p "   IP:port: " PROMPTED_TARGET
    if [ -n "$PROMPTED_TARGET" ]; then
        CONNECT_TARGET="$PROMPTED_TARGET"
        attempt_wireless_connect "$CONNECT_TARGET"
        mapfile -t READY_DEVICES < <(get_ready_devices)
        if [ -z "$TARGET_SERIAL" ]; then
            for dev in "${READY_DEVICES[@]}"; do
                if [ "$dev" = "$CONNECT_TARGET" ]; then
                    TARGET_SERIAL="$CONNECT_TARGET"
                    break
                fi
            done
        fi
    fi
fi

if [ "${#READY_DEVICES[@]}" -eq 0 ]; then
    UNREADY="$("$ADB" devices -l | awk 'NR > 1 && NF > 0 && $2 != "device"')"
    echo "❌ No ready Android device detected via USB or Wireless ADB."
    if [ -n "$UNREADY" ]; then
        echo ""
        echo "   Detected unready ADB entries (check phone prompt or reconnect wireless port):"
        echo "$UNREADY" | sed 's/^/   /'
    fi
    echo ""
    echo "   USB Debugging:"
    echo "   1. Settings → About → Tap 'Build Number' 7×"
    echo "   2. Settings → Developer Options → Enable USB Debugging"
    echo "   3. Connect via USB and accept the debugging prompt"
    echo ""
    echo "   Wireless Debugging (Android 11+):"
    echo "   1. Settings → Developer Options → Enable Wireless Debugging"
    echo "   2. First time: ./install.sh --pair <ip>:<pair_port> -c <ip>:<connect_port>"
    echo "   3. Already paired: ./install.sh <ip>:<connect_port>  (or ./install.sh --wireless)"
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
        "$ADB" devices -l
        exit 1
    fi
elif [ "${#READY_DEVICES[@]}" -gt 1 ]; then
    # Check whether all entries refer to the same physical device (e.g. mDNS TLS + ip:port or USB + wireless).
    UNIQUE_HW=""
    SINGLE_HW=true
    PREFERRED_USB=""
    for dev in "${READY_DEVICES[@]}"; do
        hw="$("$ADB" -s "$dev" shell getprop ro.serialno 2>/dev/null | tr -d '\r\n' || true)"
        if [ -z "$hw" ]; then
            SINGLE_HW=false
            break
        fi
        if [ -z "$UNIQUE_HW" ]; then
            UNIQUE_HW="$hw"
        elif [ "$UNIQUE_HW" != "$hw" ]; then
            SINGLE_HW=false
            break
        fi
        if [ -z "$PREFERRED_USB" ] && [[ "$dev" != *:* ]] && [[ "$dev" != *"_adb-tls-connect"* ]]; then
            PREFERRED_USB="$dev"
        fi
    done

    if [ "$SINGLE_HW" = true ] && [ -n "$UNIQUE_HW" ]; then
        TARGET_SERIAL="${PREFERRED_USB:-${READY_DEVICES[0]}}"
        echo "ℹ️  Same device ($UNIQUE_HW) reachable via multiple ADB transports; using $TARGET_SERIAL."
    elif [ -t 0 ]; then
        echo "📱 Multiple devices connected. Select a target:"
        "$ADB" devices -l
        for idx in "${!READY_DEVICES[@]}"; do
            echo "  $((idx + 1))) ${READY_DEVICES[$idx]}"
        done
        read -r -p "Choice [1-${#READY_DEVICES[@]}]: " DEV_CHOICE
        if [[ "$DEV_CHOICE" =~ ^[0-9]+$ ]] && [ "$DEV_CHOICE" -ge 1 ] && [ "$DEV_CHOICE" -le "${#READY_DEVICES[@]}" ]; then
            TARGET_SERIAL="${READY_DEVICES[$((DEV_CHOICE - 1))]}"
        else
            echo "❌ Invalid selection."
            exit 1
        fi
    else
        echo "❌ Multiple distinct devices connected (${#READY_DEVICES[@]}). Specify one with -s <serial>:"
        "$ADB" devices -l
        exit 1
    fi
else
    TARGET_SERIAL="${READY_DEVICES[0]}"
fi

echo "📱 Using device: $TARGET_SERIAL"

if [ "$REINSTALL" = true ]; then
    echo "🗑️  Uninstalling previous version..."
    "$ADB" -s "$TARGET_SERIAL" uninstall "$APP_ID" 2>/dev/null || true
fi

echo "📲 Installing Juji DAW..."
"$ADB" -s "$TARGET_SERIAL" install -r -t "$APK_PATH"

echo ""
echo "✅ Juji DAW installed successfully on $TARGET_SERIAL!"
echo ""
echo "   Launch the app from your app drawer (icon: 'Juji DAW')"
echo "   or run: adb -s $TARGET_SERIAL shell monkey -p $APP_ID 1"
echo ""
echo "📋 To view logcat: adb -s $TARGET_SERIAL logcat -s JujiDaw"
