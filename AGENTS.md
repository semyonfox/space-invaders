# AGENTS.md

attribution: off

Java Swing coursework game (CT2110). No build tool, no tests, no CI.

- build and run from the repo root: `javac -d out src/*.java && java -cp out InvadersApplication`. sprites load from `./sprites` relative to the working directory
- the game loop in `InvadersApplication.run()` owns all game state. key and mouse listeners run on the swing EDT and must only set request flags, never touch `bullets`, `aliens` or money directly
- README is the user-facing doc. keep its numbers (costs, speeds, caps) in sync with the code
