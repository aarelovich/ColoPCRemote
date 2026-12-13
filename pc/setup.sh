#!/bin/sh
# One-time setup for the ColoPCRemote PC server.
#
# Run it as the normal desktop user who will be logged in on the TV:
#     sh pc/setup.sh
# Do NOT run it as root (not with sudo, and not from a root login / su shell).
# The script calls sudo itself for the steps that need it. The rest has to run
# as your own user, because it:
#   - adds *the current user* ($USER) to the 'input' group, and
#   - installs a systemd *user* service in the current user's home folder.
# Run as root, both of those would apply to root instead of you.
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

echo "== Installing the systemd user service (starts at login)"
mkdir -p "$HOME/.config/systemd/user"
sed "s#%h/Documents/repos/ColoPCRemote/pc#$DIR#" "$DIR/colopc.service" \
  > "$HOME/.config/systemd/user/colopc.service"
systemctl --user daemon-reload
systemctl --user enable colopc.service

echo
echo "Done. Log out and back in (or reboot) so the new 'input' group applies."
echo "The server will then start automatically. Check it with:"
echo "  systemctl --user status colopc"
