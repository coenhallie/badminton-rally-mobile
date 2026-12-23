#!/bin/zsh
# bl.sh script.py args...   run a script on the athlete, quietly
cd "$0:A:h"; blender -b ../../output/drill3d/player.blend --python-exit-code 1 --python "$1" -- "${@:2}" 2>&1 | grep -E '^OUT|Error|Traceback|line [0-9]'
