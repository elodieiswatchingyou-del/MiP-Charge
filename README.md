# MiP-Charge

Paper 1.21.1 cooperative four-terminal memory charging puzzle. Server-side only; no client mod or resource pack required.

## Build
Requires Java 21 and Maven:
`mvn clean package`

The plugin JAR is generated at `target/MiP-Charge-1.0.0.jar`. GitHub Actions builds it on every push and also supports manual runs.

## Setup
1. Put the JAR in the Paper server's `plugins` folder and restart.
2. Look directly at the block that should act as terminal 1 and run `/charge bind 1`.
3. Repeat for terminals 2, 3 and 4. Bind each physical terminal to a unique number.
4. Use `/charge status` to verify the four bindings.

## Gameplay
- Right-click terminal 1 to start the shared challenge.
- The four terminals must be completed in order: 1 → 2 → 3 → 4.
- Each terminal has three memory stages. Each stage displays a three-node sequence; players reproduce it by clicking the glowing nodes in the inventory GUI in the exact order shown.
- Available nodes per terminal: 3 for terminal 1, 4 for terminals 2 and 3, and 5 for terminal 4.
- All players share one sequence and one progress state, so different players can operate different physical terminals.
- Completing a terminal opens the next terminal. The team has five seconds to right-click that next physical terminal and begin; otherwise the entire challenge fails and resets to terminal 1.
- Any incorrect input fails and resets the challenge.
- Successful completion is announced to the server. Online admins receive a success record including completion time and participants.

## Commands
| Command | Description |
|---|---|
| `/charge bind <1-4>` | Bind the block you're looking at (within 6 blocks) to a terminal |
| `/charge unbind <1-4>` | Remove a terminal binding |
| `/charge status` | Show bindings and current challenge status |
| `/charge reset` | Force-reset the challenge |
| `/charge last` | Show the latest successful completion record |

All commands require `mipcharge.admin` (default: operators).

Terminal bindings and the latest success record are stored in the plugin config.
