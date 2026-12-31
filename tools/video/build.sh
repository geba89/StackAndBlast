#!/bin/bash
# build.sh COPY : add the robot player to COPY, a throw-away copy of the project made for simulator builds. Never run it on the project itself.
set -e
HERE="$(cd "$(dirname "$0")" && pwd)"; C="$1/StackAndBlast"
[ -d "$C" ] && [ "$(cd "$1" && pwd)" != "$(cd "$HERE/../.." && pwd)" ] || { echo "give a copy of the project"; exit 1; }
cp "$HERE/Player.swift" "$HERE/DemoScene.swift" "$C/App/"
# The robot uses the same functions as a finger; they are private in the app
sed -i '' -E 's/private (func (resetBoard|dealTray))/\1/; s/private\(set\) (var (state|grid|tray))/\1/' "$C/Engine/GameEngine.swift"
sed -i '' -E 's/private (func (pickUp|moveDraggedPiece|originOffset|cleanupDragState|scenePosition)|var trayPieceNodes)/\1/' "$C/Views/Game/GameScene.swift"
sed -i '' -E 's/private (func syncScene)/\1/; s/^        case "board":$/        case "demo": demoStart()\
        case "board":/' "$C/ViewModels/GameViewModel.swift"
sed -i '' 's/case "board", "gameover":/case "board", "gameover", "demo":/' "$C/App/ContentView.swift"
sed -i '' 's/^    private func playBuffer(_ buffer: AVAudioPCMBuffer, volume: Float) {$/&\
        DemoSound.shared.add(buffer, volume: volume)/' "$C/Services/AudioManager.swift"
sed -i '' 's/private var musicBuffer/var musicBuffer/' "$C/Services/AudioManager.swift"
