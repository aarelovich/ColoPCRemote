#!/bin/sh
# One-time setup for the ColoPCRemote PC server.
#
# Run it as the normal desktop user who will be logged in on the TV:
#     sh pc/setup.sh
# Do NOT run it as root (not with sudo, and not from a root login / su shell).
# The script calls sudo itself for the steps that need it. The rest has to run
# as your own user, because it:
#   - adds *the current user* ($USER) to the 'input' group, and
#   - installs a boot-time service that runs the server *as the current user*.
# Run as root, both of those would apply to root instead of you.
# Safe to run again: every step can be repeated.
set -e
if [ "$(id -u)" -eq 0 ]; then
  echo "Error: this is running as root. Log in as your normal user and run:"
  echo "    sh pc/setup.sh"
  echo "(It will ask for your sudo password when it needs it.)"
  exit 1
fi
DIR="$(cd "$(dirname "$0")" && pwd)"

echo "== Installing python3-evdev (needs sudo)"
sudo apt-get install -y python3-evdev

echo "== Allowing the 'input' group to use /dev/uinput"
echo 'KERNEL=="uinput", GROUP="input", MODE="0660", OPTIONS+="static_node=uinput"' \
  | sudo tee /etc/udev/rules.d/99-colopc-uinput.rules >/dev/null
echo uinput | sudo tee /etc/modules-load.d/colopc-uinput.conf >/dev/null
sudo modprobe uinput
sudo udevadm control --reload-rules
sudo udevadm trigger --name-match=uinput
sudo usermod -aG input "$USER"

echo "== Removing the old per-login (user) service, if present"
systemctl --user disable --now colopc.service 2>/dev/null || true
rm -f "$HOME/.config/systemd/user/colopc.service"
systemctl --user daemon-reload

echo "== Installing the system service (starts at boot, works on the login screen)"
sed -e "s#__USER__#$USER#" -e "s#__DIR__#$DIR#" "$DIR/colopc.service" \
  | sudo tee /etc/systemd/system/colopc.service >/dev/null
sudo systemctl daemon-reload
sudo systemctl enable colopc.service

echo
echo "Done. Reboot so everything starts fresh."
echo "The server will then start automatically at boot. Check it with:"
echo "  systemctl status colopc"
