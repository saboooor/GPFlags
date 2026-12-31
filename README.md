See the readme on [Modrinth](https://modrinth.com/plugin/gpflags/).

## Server data and recovery

Back up the world, GriefPrevention data, and `plugins/GPFlags` together before changing versions.

- A failed flag load keeps the previous flags in memory and pauses edits. Check the log, repair `flags.yml`, and run `/gpflags reload`. A missing or blank file is valid on first use. To intentionally reset a populated file during reload, write an empty YAML mapping (`{}`).
- Flags provided by unavailable integrations are preserved when saving. Known flag records accept the legacy scalar format or the `params` and `value` fields.
- In each world's settings, `Clear Flags On Transfer Claim` defaults to false. The older `Reset Flags On Transfer Claim` is read when the current key is absent. Enabling this clears the transferred claim's local flags on an ownership change, including stored integration flags.
- GPFlags reads saved settings for worlds that load after startup. Only loaded worlds get missing defaults written to the config. In worlds with `PvP Only In PvP-Flagged Claims` enabled, the entry and exit message switches work independently. Leaving a PvP claim for a world without that restriction skips the safety message.

### Claim commands

GPFlags checks access immediately for each passenger. It sends border messages and runs entry and exit commands on the next tick, using the actual destination. Multiple moves in one tick count as a single crossing from the original claim to the final one. A canceled move or a round trip in that tick runs no border commands.

`EnterPlayerCommand` and `ExitPlayerCommand` run as the moving player, with that player's permissions. `EnterCommand`, `ExitCommand` and their owner and member variants run as the console. The owner check uses the player's UUID. Entry checks membership in the destination claim and exit checks membership in the source claim.

Separate commands with `;`. Spaces around each command and empty segments are ignored. The placeholders `%owner%`, `%name%` and `%uuid%` use the relevant claim owner and the moving player's name and UUID.

### Claim game modes

`PlayerGamemode` uses the player's actual claim on the next tick after a move, teleport, respawn or flag edit. The standard `gpflags.bypass.PlayerGamemode` permission and the legacy `PlayerGamemode` permission both bypass this flag. Claim resizes, ownership transfers and trust changes also recheck the game mode of players who stay in place.

Leaving a flagged claim restores the destination world's `Default Gamemode` in place. GPFlags also releases its changes on disconnect and shutdown. A matching mode the player already had, or a different mode set later by another plugin, stays untouched on exit. If another plugin cancels a change, GPFlags skips the success message and retries a refused restoration at the next boundary.

### Claim flight

GPFlags checks flight at the player's actual destination on the next tick. Teleports between worlds still cross a boundary when the coordinates match. A canceled or redirected teleport cannot grant flight at the abandoned destination.

GPFlags tracks flight it enables during the current session. Leaving the area, disabling the last matching flag, disconnecting or stopping the plugin releases that grant. It rechecks active grants once per second so permission expiry and removed world or default flags also take effect while a player stands still. Another matching grant keeps flight available.

Flight already enabled by another plugin stays available in unrestricted areas. Explicit `NoFlight` restrictions still apply. Bukkit exposes a single flight switch, so a second plugin enabling flight after GPFlags has already enabled it cannot be detected separately.

Changing game modes rechecks local flight rules on the next tick. A player who loses flight high above the ground gets protection for the immediate fall. The once-per-second check clears unused protection after a safe landing, entering water or resuming flight. Respawning, changing worlds and disconnecting also clear it.

### ChangeBiome

Changes, resizes and restores share a server-thread queue. A tick validates one snapshot or works on at most one chunk. Minecraft stores biomes in 4 × 4 × 4 cells. A cell touching a claim boundary can also cover blocks outside it. Overlapping edits from neighboring claims or external editors cannot be separated within that cell.

The first change records the original biomes under `biome-backups/<claim ID>/`. Keep this directory for as long as the flag is in use. Shrinking a claim restores the cells it releases. Removing the flag restores the remaining cells. A `pending` file records interrupted work. On startup, reload or world load, GPFlags checks the world and saved flag before resuming. It uses the claim's current boundaries.

If a job stops, keep its backups and check the log. Restore any missing biome definitions or repair damaged files from a known good backup, then reload. If the pending operation conflicts with the current flag, review the claim before explicitly setting or unsetting the flag again. The queue cannot coordinate a hard crash with Minecraft's separate world saves.

### Vault trust purchases

The four purchase commands require an active offer. BuyAccessTrust, BuyContainerTrust and BuyBuildTrust use local claim flags. BuySubclaim also accepts an inherited offer in a subdivision and reserves the subdivision by saving a local off value before charging the buyer. Prices must be finite nonnegative decimals that round-trip through Vault's double precision API. The zero price grants trust without a payment. As before, paid admin claims have no owner payout.

Each purchase uses one economy provider. Confirmed payout refusal triggers one refund. A missing response, unexpected amount, interruption or failed refund leaves a record in `trust-purchases/<claim ID>.yml`. Further purchases for that claim pause. The plugin counts unresolved records at startup when Vault is available. It never replays an uncertain payment.

If a record remains, keep a copy and reconcile it with the provider and claim history before moving it out of the directory.

1. Check the buyer, owner, claim, price, time and last stage. The stage identifies the operation about to be attempted. Check the provider ledger to determine whether it finished.
2. Verify the buyer's trust and the local BuySubclaim override. A completed subclaim sale includes build and manage trust and a disabled local offer. A canceled inherited offer should have its local override removed.
3. Resolve missing payouts, refunds and permissions once. Retain the record outside `trust-purchases` for support. Removing the live record allows a fresh purchase.

## Local tests

Use JDK 21 and Maven with the project's API dependencies available. Run `mvn clean verify`. The tests use temporary data folders and simulated server operations.
