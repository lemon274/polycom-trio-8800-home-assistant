#!/usr/bin/env bash
# Gets the newest version, builds the app with your own settings and installs it on the Trio.
#   ./update.sh           do nothing if everything is already current
#   ./update.sh --force   build and install anyway, for example after a factory reset
set -euo pipefail

say() { printf '\n%s\n' "$*"; }
same() { git diff --quiet "$1" HEAD -- "$2" 2>/dev/null; }

main() {
    cd "$(dirname "$0")"
    [ -f config.env ] || { echo 'config.env is missing. This updates a finished setup; for the first one see docs/setup.md.' >&2; exit 1; }
    [ -f .trio-cert ] || { echo "Run 'python3 tools/trio.py pin' first (see docs/setup.md)." >&2; exit 1; }
    if [ -d .git ]; then
        say 'Looking for a newer version…'
        git pull --ff-only --autostash
        now="$(git rev-parse HEAD) $(git diff HEAD -- app tools | cat - config.env | sha256sum | cut -c1-16)"
    else
        say 'This folder was not made with git clone, so it cannot fetch updates. Building what is here.'
        now=none
    fi
    # What was installed last time: a commit, and a fingerprint of the settings and local changes.
    last=$(cat app/out/installed 2>/dev/null || true)
    version=$(python3 tools/settings.py version)
    if [ "$now" != none ] && [ "$now" = "$last" ] && [ "${1:-}" != --force ]; then
        say "Version $version is already installed. Nothing to do."
        exit 0
    fi
    app/setup.sh
    app/build.sh
    python3 tools/trio.py install
    echo "$now" > app/out/installed
    say "The Trio now has version $version."

    old=${last%% *}
    if [ -n "$old" ] && [ "$now" != none ]; then
        same "$old" custom_components ||
            say 'The Home Assistant part changed too. Update "Trio Local" in HACS, or copy custom_components/trio_local again, then restart Home Assistant.'
        same "$old" homeassistant/automations ||
            say 'The music commands changed too. Run homeassistant/automations/make.py and paste the two files again (see docs/setup.md, step 8).'
    elif [ -z "$old" ]; then
        say 'First time with this command: make sure the Home Assistant part is current too (docs/setup.md, step 4).'
    fi
    echo 'What is new: CHANGELOG.md'
}

# Read completely before running, because the update may replace this file.
main "$@"
exit
