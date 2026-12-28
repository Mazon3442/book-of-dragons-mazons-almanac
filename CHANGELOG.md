# Changelog

All notable changes to Book of Dragons: Mazon's Almanac. Newest first.

## 0.6.6

Less text on screen. Nothing about how the Almanac plays has changed.

### Changed
- **Helper text:** the explanations on the Dragon Editor, Sketchbook and stable naming screens are gone. The ones worth keeping are tooltips: hover over the Loyalty slider, the befriend button, the dragon in the color picker or a saved look.
- **Messages:** the lines above the hotbar no longer repeat what the item's tooltip says. The Stable Plate's tooltip now says how to link a trough.

## 0.6.5

An update for the new Book of Dragons, and a round of fixes for stables, troughs and the Sketchbook. **Needs Book of Dragons 1.4.3 and FAUNA Engine 1.4**, which were rebuilt so deeply that older Almanac versions can't run with them. Tested against both with NeoForge 21.1.268, and in the full game client with Spatial GUI 1.13.2. Update the server and every player together: 0.6.5 can't connect to 0.6.4 or older.

### Changed for Book of Dragons 1.4.3
- **Everything the Almanac does with a dragon** now goes through Book of Dragons' new dragon parts. Its new yaks and its own eels are left alone.
- **Chest feeding:** a chest now hangs from the saddle, so a dragon needs a saddle and a chest to eat from it. **Before updating, put a saddle on every dragon that wears only a chest:** Book of Dragons 1.4.3 drops that chest's contents on the ground when the dragon loads. A dragon with both keeps everything.
- **Stat ratings:** a rating still makes a species stronger or weaker, and Light Furies have them too. It no longer changes the letters in the Book, which now compare the species with each other.
- **Dragon Editor:** the health choices follow each species' own stats.
- **Beyond the Bond:** 0.1.4 was made for Book of Dragons 1.4.2 and doesn't run on 1.4.3. The Almanac's support for it is kept for when it updates.

### Improved
- **Stable Signs:** held dragons are checked every tick and let go as soon as they need food or sleep, start eating, take damage or leave their stay order. A sign also leaves a different obedience override alone.
- **Mind repair:** dragons are checked before their first AI update after loading. If the old stable bug left a broken value anywhere in its mind, it is cleared before it can spread. Valid feelings, taming and bond are kept.
- **Safety:** three more places where a future Book of Dragons or FAUNA Engine update could have crashed the game now switch off instead.
- **Versions:** the Almanac now only starts with the Book of Dragons and FAUNA Engine versions it was made for (1.4.3 and 1.4). With a newer one the game tells you to update the Almanac, instead of risking your world.

### Fixed
- **Sketchbook:** Undo now puts back the dragon's exact look, including the hidden colors it can pass on. A dragon wearing a look its species doesn't normally have, such as Beyond the Bond's albino and melanistic colors, is shown as it is, and Undo no longer turns it into a common color.
- **Gronckles and gold ore:** gold ore in a chest no longer stops a Gronckle eating its other food, and the Feeding Trough no longer uses gold ore up for nothing.
- **Feeding Trough:** it no longer walks a dragon that is asleep, incapacitated or fighting over to the food, and no longer loses the food it had set out when the area is reloaded or the trough is broken.
- **Slow trough feeding:** a hungry dragon that didn't walk to the food got only one meal about every 20 seconds. It is now fed until it is full. A dragon told to stay or follow is also fed when another dragon eats the food that was set out; before, it could be passed over.
- **Stat ratings:** changing one in the config can no longer revive a dragon that is dying.
- **Stat ratings on servers:** a dragon you ride now uses the server's ratings instead of the ones in your own config.

## 0.6.4

Wood types for the stable and trough, and refreshed art. Tested against Book of Dragons 1.4.2, FAUNA Engine 1.3 and NeoForge 21.1.268, with and without Beyond the Bond 0.1.4, and in the full game client.

### New
- **Wood types for the Stable Plate, Stable Sign and Feeding Trough:** each now comes in oak, spruce, birch, jungle, acacia, dark oak, mangrove, cherry, bamboo, crimson and warped. Craft a trough from that wood's slabs, or a plate with that wood's planks in the top middle (`IPI` / `ILI`: iron, planks, iron over iron, leather, iron). A sign's lettering is dark on the pale woods so it stays readable.

### New textures
- **Feeding Trough:** darker spruce grain and a carved dragon emblem.
- **Stable Sign and Stable Plate:** the spruce palette, on the placed sign and the held plate.
- **Dragon Editor:** a new item icon, held model and editor screen.
- **Sketchbook:** a new item icon, held model and book pages.

### Improved
- **Sketchbook:** the book scales to fit the window, and its page turns and labels are tidier.

### Fixed
- **Dragon Editor labels:** long row labels such as Nervousness, Overwing Color and Face/Limb Color 1 are drawn smaller to fit instead of being cut off.

### Changed
- The original sign, plate and trough are now the spruce ones, and keep their ids, so the ones already in your world stay as they are. Slabs and planks of woods from other mods still make the spruce ones.
- The Stable Plate's recipe takes one of that wood's planks in place of the top middle iron ingot.

## 0.6.3

A fix for stable dragons that grew exhausted and stopped trusting their owners. Tested against Book of Dragons 1.4.2, FAUNA Engine 1.3 and NeoForge 21.1.268, with and without Beyond the Bond 0.1.4, and in the full game client. Update as soon as you can, and keep the Almanac installed: dragons the bug reached are only mended while it is.

### Fixed
- **Stable dragons growing exhausted and untrusting:** when the Stable Plate let a dragon go to eat or sleep while its owner was nearby, it could leave broken values (NaN, "not a number") in the dragon's mind. The dragon then never settled down to sleep, so it grew exhausted, and its fear, anger and liking toward its owner turned into broken values. FAUNA Engine saves these with the dragon, so the damage stayed after a restart, and even after removing the Almanac. The Stable Plate now lets dragons go without ever writing a broken value.

### New
- **Mind repair:** about every 30 seconds, each dragon is checked for broken values. A dragon that has them is mended: the broken values become neutral, it can sleep again, and it keeps its taming and bond. Its broken feelings toward its owner come back neutral, so it may need a few Dragon Treats to warm up again. Each repair is noted in the log.

## 0.6.2

New textures. Nothing else changes.

### Changed
- **New textures:** the Eel (its skin, the raw and cooked Eel items and the spawn egg), Sage Leaves, Fruiting Sage Leaves, the Sage Sapling and the Dragon Repellent Block.

## 0.6.1

New textures. Nothing else changes.

### Changed
- **New sprites:** Dragon Nip (and the Calmed effect icon), both halves of Dragon Nip Grass, Dragon Poultice, Dragon Repellent and the Bucket of Eel.

## 0.6.0

Stables that look after their dragons, and a warning before a dragon turns on you. Tested against Book of Dragons 1.4.2, FAUNA Engine 1.3 and NeoForge 21.1.268, with and without Beyond the Bond 0.1.4, and in the full game client. Everything that uses Beyond the Bond is optional: without it, those lines and checks simply don't appear.

### New
- **Stable troughs:** right-click a Feeding Trough with a Stable Plate linked to a roost, and the trough feeds only the dragons assigned to that roost, anywhere within the stable's reach. Wild dragons and visitors no longer eat the stable's food, and with hoppers the stable runs itself. The plate isn't used up, so keep a spare one as the stable's key. Use it on the trough again to undo. Dragons the stable holds are still fed where they stay and are never walked away from their post. If the roost is broken, the trough goes back to feeding every dragon in reach.
- **Stable roster:** sneak and right-click a Stable Sign to see each of the stable's dragons with its food, health, whether it is asleep or tired, and whether it is angry with or afraid of its owner, plus the stable's troughs and how much food they hold.
- **Stable comfort, with Beyond the Bond:** the roster also says when a stable dragon dislikes the climate or weather where it stays, and what may help (water and shade, a fire or lantern nearby, or a roof). Beyond the Bond never moves a dragon that is told to stay, so a stable dragon can't go looking for a better spot by itself. Without Beyond the Bond these lines simply don't appear.
- **Grudge warnings:** FAUNA Engine 1.3 makes a dragon angry with anyone who hits it, even by accident with a sweeping sword or a stray arrow, and afraid of anyone who startles or crowds it, and it remembers. When one of your tamed dragons grows angry with you or afraid of you, you now get one warning in chat naming it, so you can calm it with Dragon Treats before it turns on you. You are not warned again until it has calmed down, and never more than once every five minutes per dragon. If you are offline, the warning waits until you are back. The warning changes nothing about the dragon. Turn it off with `warn_owner` in the config.

### Changed
- **Sagefruit:** a new item sprite.

## 0.5.0

A safety release. Nothing in it should change how your game plays, except that dragons hurt by older versions make peace with you. Tested against Book of Dragons 1.4.2, FAUNA Engine 1.3 and NeoForge 21.1.268, with and without Beyond the Bond 0.1.4, and in the full game with Spatial GUI 1.13.2 (with YACL 3.8.2).

### Fixed
- **Dragons that turned on you:** FAUNA Engine 1.3 keeps grudges in long-term memory, so a dragon that turned hostile under the old Stable Plate (before 0.4.3) or Sagefruit (before 0.4.1) bugs could stay angry at you after the fix. Every tamed dragon those features touched now forgives its owner once, automatically. It stays tamed, and its bond is unchanged.
- **Feeding Trough:** it no longer walks a dragon that is following you over to the food. It only walks wild dragons and tamed ones left free to roam. Others are fed where they are.
- **Sketchbook:** the strip between the covers of the Sketchbook in your hand showed the purple-and-black missing texture. It now has the spine's leather.

### New
- **Dragon Treat:** each treat now also eases a dragon's anger and fear toward you a little. Four treats calm the angriest dragon. A treat is accepted at full bond while the dragon is still upset with you.
- **Works with Beyond the Bond:** with [Beyond the Bond](https://www.curseforge.com/minecraft/mc-mods/beyond-the-bond) 0.1.4 or newer installed, the Feeding Trough and chest feeding serve each dragon the food it loves first and never a food it hates. Tested with both mods loaded together.
- **Feeding Trough:** it no longer serves eels, which dragons dread. Chest feeding already skipped them.

### Safety
- **No more crash loops from updates:** if a future Book of Dragons or FAUNA Engine update breaks one of the Almanac's features, that feature switches itself off until restart instead of crashing your world. A dragon the Stable Plate was holding is let go. Operators get a red chat message naming the feature, and the log has the details to report.
- **Stat ratings:** the Almanac no longer touches dragon genetics at all unless you have set a stat rating in the config. Before, it re-applied the species' ranges every time a player joined.
- **Spatial GUI:** if a newer Spatial GUI changes what the flight picking fix hooks into, the fix switches off instead of crashing the client.
- **Startup check:** when the game starts, the Almanac checks that everything it uses in Book of Dragons and FAUNA Engine is still there. If an update removed something, only the features that use it are switched off, before any world loads. The log names exactly what is missing, and operators are told when they join. Before, a missing piece was only found the first time a feature tried to use it, with a dragon involved.
- **Dragon Editor:** it now refuses impossible numbers. A modified client could send one that left a dragon with broken health or personality for good. Dragons whose saved personality was already damaged this way get their natural one back for those traits when they load.
- **Stable Sign:** spectators and adventure-mode players can no longer rename one.
- **Removing the Almanac:** tested to leave ordinary dragons behind. They stay tamed by you with their bond, nothing holds them in place, and they keep their natural personality.

## 0.4.3

A fix for dragons assigned to a roost with a Stable Plate that turned hostile to everyone and stopped eating and sleeping. Update as soon as you can. Affected dragons calm down once they have eaten and slept, and nothing needs resetting.

### Fixed
- **Stable Plate:** a held dragon is now let go completely as soon as it starts getting hungry (20%) or tired (30%), and held again only once it has eaten and slept. In 0.4.1 it was only loosened, and only at 35%. Under a stay order the plate's hold stops a dragon going to eat and halves its urge to sleep. A hungry dragon starts treating nearby players as prey from 30% hunger (the most aggressive species), so roost dragons went hungry, went short on sleep, and turned on everyone nearby, owner included. Now the hold always lets go well before that.
- **Stable Sign status:** a dragon that has been let go now shows as "let go to eat or sleep".

## 0.4.2

### New
- **Config:** "Rarer looks need bond" (`require_bond` under `sketchbook`). Turn it off to let owners pick any color or marking in the Sketchbook straight away, whatever their dragon's bond. Paste then applies every part of a saved page too. It is on by default, so nothing changes unless you turn it off. On a server, the server's setting decides.

## 0.4.1

A fix release for tamed dragons that ignored their owner, stood around, got exhausted or turned hostile. Update as soon as you can. Dragons that were affected recover on their own once they have slept and eaten.

### Fixed
- **Stable Plate:** it now holds only the dragons assigned to that roost, and only while they are under a stay order. Before, it pinned every tamed dragon near the roost, so they ignored calls and follow orders and went tired and hungry.
- **Stable Plate:** a held dragon is let go to sleep or eat when either need reaches 35%, instead of waiting until tiredness hit 50%.
- **Eels:** tamed dragons no longer run from eels at all. They still sniff and hiss at eel items and refuse to eat them. Before, a live eel in a river, or you holding an Eel, Cooked Eel or a bucket of eel, sent your dragons running for up to a minute. During that time they ignored your calls and orders, could get stuck trying to reach a spot they couldn't get to, and didn't sleep. Wild dragons still run, but not while ridden or stuck.
- **Sagefruit:** a dragon now only befriends dragons with the same owner, or other wild dragons if it is wild. Before, it could make your tamed dragon permanent pack mates with a wild dragon. When you then fought that wild dragon, your own dragons sided with it and turned hostile to you. Friendships like that from older versions are undone automatically, and your dragons go back to judging that dragon normally.
- **Feeding Trough:** it no longer walks a dragon you are riding, or one under a stay order, over to the food. It feeds them where they are instead.

### New
- **Config:** "Dragons fear eels" turns the eel fear off.

## 0.4.0

### New
- **Sketchbook bond:** the book now shows the dragon's bond and what it needs for the next unlock, for example "Bond 42 / 50 for rare".
- **Sketchbook Page:** press Save in the Sketchbook to get a page holding the dragon's colors and markings. Press Paste in the book of another dragon of the same kind to apply a page you're carrying. Looks that dragon hasn't earned the bond for are skipped, and the page isn't used up.
- **Undo:** puts the dragon back to how it looked when you opened the book.
- **Status:** sneak and right-click a Feeding Trough or a Stable Sign with an empty hand to see who is in reach, who is hungry, how full the trough is, and how the stable is holding its dragons.

### Changed
- The Sketchbook network protocol changed, so the client and server both need 0.4.0.

## 0.3.3

### New
- **Dragon Nip Grass:** Bone Meal now spreads it to nearby open ground.
- **Tooltips:** Dragon Root Seeds, Eel, Cooked Eel and the Sketchbook now say where they come from and what they do, so the hint shows in JEI, EMI and REI too.

### Fixed
- **Spatial GUI:** the flight picking fix works again on Spatial GUI 1.12, which renamed two methods the Almanac hooks. It still works on earlier 1.x versions.

## 0.3.1

### Changed
- **Sage trees:** they now generate about 1 in 40 chunks, up from 1 in 300, so Sagefruit is easier to find.

## 0.3.0

### New
- **Sketchbook:** a reusable item that opens a book on one of your own tamed dragons and edits its colors and markings.
  - Crafting: Book + Ink Sac + Feather + any dragon scale, shapeless.
  - The dragon sits in a page-turning book with a real page-curl animation. Page corners, the arrow keys and scrolling all turn pages.
  - Italic pixel font, larger centered titles, and paint dabs tinted from the dragon's own palette.
  - A flat icon in the inventory and a 3D leather book in your hand, on the ground and in item frames.
  - What it offers depends on bond. Common looks are always available, and uncommon, rare and very rare unlock at bond 25, 50 and 90 out of 100. Locked options show a padlock and the bond they need, and the server enforces them. The thresholds are in the config.
  - Page flip setting in the client config: `MESH`, `SIMPLE` or `OFF`.
- **Cooked Eel:** cook an Eel in a furnace, smoker or campfire. It restores as much as cooked cod.
- **Dragon Root seeds:** the root now grows in stages from seeds. It grows in regular dirt and grows faster on farmland.

### Changed
- **Dragon Nip Grass:** break it with any tool, or your bare hand, for 1 to 2 Dragon Nip. It used to need a sword. Shears still give you the grass to replant.
- **Chest feeding:** a tamed dragon with a chest now starts eating when its food drops to 7 and keeps eating until it is full, instead of one item at a time. The start level is a config option.
- **Dragon Editor:** its Variants tab now shares code with the Sketchbook. It looks and works as before.

### Eels
- Killing an eel now drops an Eel.
- All dragons, wild or tamed, are scared of live eels and back away from them.
- Dragons are disgusted by eel items and buckets, whether lying on the ground, held or offered. They refuse them and never eat them from a chest.

### Config
- New "Sketchbook" bond thresholds.
- New "Dragon feeding" start level.

## 0.2.2

### Fixed
- **Spatial GUI:** menu clicks no longer land in the wrong place while riding a flying dragon, when Spatial GUI 1.x is installed. Client-side only, and it does nothing without Spatial GUI.
- **Stable Plate:** a held dragon now rests when it is tired, using the dragon's real fatigue.

## 0.1.0

First release: Dragon Nip, Dragon Poultice, Dragon Treat, Dragon Repellent and its block, Dragon Root, Sagefruit and Sage trees, Eels, the Feeding Trough, the Stable Plate and the Dragon Editor.
