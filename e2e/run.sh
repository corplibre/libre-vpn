#!/bin/bash
# End to end: a device owner delivers the configuration, and the app connects to a WireGuard
# peer on this machine without being opened. Needs a throwaway emulator without accounts.
#   usage: e2e/run.sh <app.apk>     (SERIAL overrides the emulator, default emulator-5590)
set -u
here=$(cd "$(dirname "$0")" && pwd)
out=$here/out
apk=$1
D=${SERIAL:-emulator-5590}
PKG=info.rex.libre.vpn
pass=0 fail=0

a() { adb -s "$D" "$@"; }
dpc() { a shell am broadcast -n test.dpc/.Push --es pkg $PKG "$@" >/dev/null; }
# push PYTHON_EXPRESSION: c1 and c2 are the two client configurations.
push() {
    local encoded
    encoded=$(cd "$out" && python3 -c "
import base64, json
c1 = open('client1.conf').read(); c2 = open('client2.conf').read()
office = {'name': 'office', 'config': c1}
print(base64.b64encode(json.dumps($1).encode()).decode())")
    dpc --es restrictions "$encoded"
}
always_on() { dpc --es always_on "$1"; }

# The address the peer saw us as, if the request went through the tunnel.
seen_as() {
    a shell "printf 'GET / HTTP/1.0\r\n\r\n' | timeout 4 nc 10.99.0.1 80" 2>/dev/null |
        sed -n 's/^hello over wireguard, \(10\.99\.0\.[0-9]*\).*/\1/p'
}
via() { [ "$(seen_as)" = "$1" ]; }
interface_up() { a shell ip -4 addr | grep -q 'inet 10\.99\.0\.'; }
interface_down() { ! interface_up; }
unreachable() { interface_up && [ -z "$(seen_as)" ]; }
screen() { a shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; a shell cat /sdcard/ui.xml; }
shows() { screen | grep -q "text=\"$1\""; }
hides() { local s; s=$(screen); grep -q 'libre-vpn' <<<"$s" && ! grep -q "text=\"$1\"" <<<"$s"; }
tap() {
    local xy
    xy=$(screen | tr '>' '\n' | sed -n "s/.*text=\"$1\".*bounds=\"\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\]\".*/\1 \2 \3 \4/p" | head -1)
    [ -n "$xy" ] && read -r x1 y1 x2 y2 <<<"$xy" && a shell input tap $(((x1 + x2) / 2)) $(((y1 + y2) / 2))
}

hold() {
    local xy
    xy=$(screen | tr '>' '\n' | sed -n "s/.*text=\"$1\".*bounds=\"\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\]\".*/\1 \2 \3 \4/p" | head -1)
    [ -n "$xy" ] && read -r x1 y1 x2 y2 <<<"$xy" && a shell input swipe $(((x1 + x2) / 2)) $(((y1 + y2) / 2)) $(((x1 + x2) / 2)) $(((y1 + y2) / 2)) 1200
}

# check DESCRIPTION COMMAND...: retries for up to about 30 seconds.
check() {
    local what=$1
    shift
    for _ in $(seq 1 15); do
        if "$@"; then
            echo "PASS  $what"
            pass=$((pass + 1))
            return
        fi
        sleep 2
    done
    echo "FAIL  $what"
    fail=$((fail + 1))
}
# For "nothing should change": give the app time to react, then check once.
still() { sleep 5; check "$@"; }

wait_boot() {
    a wait-for-device
    a shell 'while [ "$(getprop sys.boot_completed)" != 1 ]; do sleep 1; done'
}

mkdir -p "$out"
(cd "$here/testserver" && GOPATH="$out/gopath" GOFLAGS=-modcacherw go build -o "$out/testserver" .) || exit 1
"$here/testdpc/build.sh" || exit 1
(cd "$out" && exec ./testserver >server.log 2>&1) &
server=$!
trap 'kill $server' EXIT

wait_boot
# Leftovers of an earlier run. The test controller is signed with a new key on every build.
a shell dpm remove-active-admin test.dpc/.Admin >/dev/null 2>&1
a uninstall test.dpc >/dev/null 2>&1
a uninstall $PKG >/dev/null 2>&1
a install -r -t "$out/testdpc.apk" >/dev/null || exit 1
a shell dpm set-device-owner test.dpc/.Admin >/dev/null 2>&1
a shell dpm list-owners | grep -q test.dpc || { echo "could not become device owner"; exit 1; }
a install "$apk" >/dev/null || exit 1
a logcat -c

echo "--- delivery (the app is never opened)"
always_on on
push "{'tunnels': [office]}"
check "always-on, then configuration: connects and carries HTTP" via 10.99.0.2
check "no activity of the app was started" bash -c "! adb -s $D shell dumpsys activity activities | grep -q '$PKG/.MainActivity'"

echo "--- update and revocation"
push "{'tunnels': [{'name': 'office', 'config': c2}]}"
check "update is applied" via 10.99.0.3
push "{'tunnels': [{'name': 'office', 'config': 'garbage'}]}"
still "broken update keeps the working tunnel" via 10.99.0.3
push "{'tunnels': []}"
check "removing the tunnel disconnects" interface_down
push "{'tunnels': [office]}"
check "delivering it again reconnects" via 10.99.0.2
push "{}"
check "removing all restrictions disconnects" interface_down

echo "--- policy"
push "{'tunnels': [office]}"
check "connected again" via 10.99.0.2
push "{'tunnels': [office], 'slot_owner': 'external'}"
check "another owner of the VPN slot: disconnects" interface_down
push "{'tunnels': [office], 'slot_owner': 'vpn_app'}"
check "owner again: reconnects" via 10.99.0.2
push "{'tunnels': [dict(office, routes='10.99.0.5/32')]}"
check "administrator routes override the configuration" unreachable
push "{'tunnels': [dict(office, apps='com.android.settings')]}"
check "an app outside the allowed list does not use the tunnel" unreachable
push "{'tunnels': [dict(office, apps='com.android.shell')]}"
check "an allowed app uses the tunnel" via 10.99.0.2
push "{'tunnels': [office, {'name': 'lab', 'config': c2}], 'active_tunnel': 'lab'}"
check "active_tunnel switches" via 10.99.0.3
push "{'tunnels': [office, {'name': 'lab', 'config': c2}], 'active_tunnel': 'office'}"
check "active_tunnel switches back" via 10.99.0.2

echo "--- reboot"
a reboot
sleep 10
wait_boot
check "after a reboot it connects by itself" via 10.99.0.2

echo "--- network change"
a shell svc wifi disable
check "Wi-Fi off, mobile data: the tunnel keeps carrying traffic" via 10.99.0.2
a shell svc wifi enable
check "Wi-Fi back: still carrying traffic" via 10.99.0.2

echo "--- configuration before always-on"
always_on off
push "{}"
check "disconnected" interface_down
a shell am force-stop $PKG
push "{'tunnels': [office]}"
always_on on
check "configuration, then always-on: connects" via 10.99.0.2

echo "--- screen"
a shell input keyevent KEYCODE_WAKEUP
a shell wm dismiss-keyguard
a shell am start -n $PKG/.MainActivity >/dev/null
check "shows the managed tunnel" shows office
check "no disconnect button unless allowed" hides Disconnect
a shell "grep -c 'android.widget.EditText' /sdcard/ui.xml" >"$out/edittexts.txt" 2>/dev/null
check "no input fields" grep -qx 0 "$out/edittexts.txt"
check "no file import unless allowed" hides "＋"
a exec-out screencap -p >"$out/managed.png"
push "{'tunnels': [office], 'allow_user_disconnect': True}"
check "disconnect button when allowed" shows Disconnect
tap Disconnect
check "disconnect button disconnects" interface_down
check "connect button is offered" shows Connect
tap Connect
check "connect button reconnects" via 10.99.0.2
push "{'tunnels': [office], 'allow_user_profiles': True}"
check "file import when allowed" shows "＋"
push "{}"
a shell am force-stop $PKG
push "{'auto_connect': False}"
a shell am start -n $PKG/.MainActivity >/dev/null
check "without configuration it says it is waiting" shows "Waiting for configuration from your administrator."
a exec-out screencap -p >"$out/waiting.png"

echo "--- without always-on: the user allows the VPN once"
always_on off
a uninstall $PKG >/dev/null
a install "$apk" >/dev/null || exit 1
push "{'tunnels': [office], 'auto_connect': True}"
a shell am start -n $PKG/.MainActivity >/dev/null
check "asks for the VPN permission" shows "Allow VPN"
check "not connected before permission" interface_down
tap "Allow VPN"
check "the system consent dialog appears" shows OK
tap OK
check "auto_connect connects after consent" via 10.99.0.2

echo "--- unmanaged device: the user loads a file"
push "{}"
a shell dpm remove-active-admin test.dpc/.Admin >/dev/null
a uninstall test.dpc >/dev/null
a uninstall $PKG >/dev/null
a install "$apk" >/dev/null || exit 1
a push "$out/client1.conf" /sdcard/Download/e2e-import.conf >/dev/null
a shell am start -n $PKG/.MainActivity >/dev/null
check "offers to add a connection" shows "＋"
tap "＋"
sleep 1
tap "Load configuration file"
sleep 3
# The picker may open on the list of recent files.
if ! shows e2e-import.conf; then
    xy=$(screen | tr '>' '\n' | sed -n 's/.*content-desc="Show roots".*bounds="\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\]".*/\1 \2 \3 \4/p' | head -1)
    read -r x1 y1 x2 y2 <<<"$xy" && a shell input tap $(((x1 + x2) / 2)) $(((y1 + y2) / 2))
    sleep 2
    tap Downloads
    sleep 2
fi
check "the file can be picked" shows e2e-import.conf
tap e2e-import.conf
check "the tunnel is listed under the file name" shows e2e-import
tap Connect
check "asks for the VPN permission" shows "Allow VPN"
tap "Allow VPN"
check "the system consent dialog appears again" shows OK
tap OK
sleep 2
tap Connect
check "the loaded tunnel carries traffic" via 10.99.0.2
tap Disconnect
check "the user can disconnect it" interface_down
# Delete is in the menu that holding the row opens.
hold wireguard
sleep 1
tap Delete
check "the user can delete it" hides e2e-import
a shell rm /sdcard/Download/e2e-import.conf

a logcat -d >"$out/logcat.txt"
check "no crash in the log" bash -c "! grep -A3 'FATAL EXCEPTION' '$out/logcat.txt' | grep -q '$PKG'"
check "no private key in the log" bash -c "! grep -qF \"\$(sed -n 's/^PrivateKey = //p' '$out/client1.conf')\" '$out/logcat.txt'"

echo "passed $pass, failed $fail"
[ $fail -eq 0 ]
