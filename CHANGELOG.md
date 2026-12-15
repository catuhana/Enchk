## Added

- *No changes in this release.*

## Changed

- Throw 16 items per tick instead of 1 in singleplayer.
- Raise enchantment search limit from 16384 to 32768.
- Count bookshelves from 15 down to 0 instead. This makes needed bookshelves require more so player would need to break
  less.
- Much faster enchantment searching and syncing.

## Fixed

- Items are not being thrown any more when the game is paused. Throwing while paused caused de-syncs.
- The throw counter kept going when an item was picked with the cursor, which stopped throwing. This caused de-syncs.
