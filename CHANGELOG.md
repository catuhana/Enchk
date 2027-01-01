## Added

- Click-to-copy support for some tooltips.
- Live manipulation stage indicators and a target item/enchantment preview in the enchanting details panel.
- `[Cancel]` buttons on dummy enchant and `Ready!` chat messages, and `[Retry]` buttons when an enchant is interrupted
  or cleared.
- Completion and mismatch feedback in chat when the final enchantment is performed.

## Changed

- Removed the `/enchk sync` command; `/enchk simulate` now syncs automatically just like `/enchk enchant`.
- Zero-throw matches now display `Dummy enchant only` instead of `0 throws (~0.0s)`.
- Enchantment searches now automatically restart if a maintained RNG action (such as eating or equipping armour) occurs
  mid-search.

## Fixed

- There's now a scrollbar for the predicted enchantments list in the enchanting details panel when entries overflow.
- Creative-mode drop rate-limiting now pauses until the next available tick instead of aborting item throwing.
- The enchanting details panel no longer highlights the target slot when a different item is placed in the table or the
  bookshelf count does not match.
