# Wall Go II

![Wall Go II banner with red and blue pieces on a four-tile board](app/src/main/res/drawable-xhdpi/banner.png)

An offline Java territory game for Android phones and Android TV. Play locally with two to four people or face a computer opponent at five difficulty levels.

On each turn, move a piece on a 7×7 board and build one wall beside it. A square moves straight. A round piece can turn a corner. Seal off territory to score points, but leave yourself room to move. The largest single territory breaks a tie on total score.

## Engineering highlights

- **One rules engine.** [Game](app/src/main/java/com/wallgo/tv/game/Game.java) handles placement, movement, walls, undo and turn order. Human input and AI decisions use the same state transitions.
- **Time-limited search.** [Computer](app/src/main/java/com/wallgo/tv/game/Computer.java) evaluates complete move-and-wall turns with iterative deepening and alpha-beta pruning. A background worker searches a copy of the position. A legal fallback keeps the game moving if time runs out.
- **Two input methods.** [GameView](app/src/main/java/com/wallgo/tv/ui/GameView.java) draws the board using Android Canvas. The yellow trail follows the actual path, including bends, and excludes steps the player undid. SoundPool plays local effects.

## Controls

| Platform | Play a turn |
| --- | --- |
| Android phone | Tap a piece and a destination. Tap each step to choose a bend. Select **Choose wall**, pick a side and tap **Build wall**. |
| Android TV | Use the D-pad to choose a piece and OK to select it. Step with the D-pad, press OK to finish moving, then choose a side and press OK to build. |

Use Undo or Back to retrace a step. From piece selection, Back opens Pause. Back again returns to the menu, where the match can be resumed.

## Build and test

Requires JDK 17 or 21, Gradle 8.14.3 and Android SDK Platform 35. The app targets API 36 and runs on API 24 or later. Configure the Android SDK locally. Use an installed Gradle distribution because this source snapshot omits the wrapper archive.

```sh
gradle :app:testDebugUnitTest :app:testReleaseUnitTest
gradle :app:assembleDebug
```

The [JUnit 4 tests](app/src/test/java/com/wallgo/tv) cover rules, scoring, AI decisions, cancellation, touch geometry, Back navigation and move feedback.

## Development

The project was written using a lot of AI assistance. Inspired by the territory game in *The Devil’s Plan*. AI coding assistants helped develop the Java implementation, explore AI strategies, write tests and refine the phone and TV controls. The in-game opponent runs entirely on the device.

This portfolio edition replaces the release legal documents with local information pages and omits advertising and distribution configuration. It includes no release binaries.
