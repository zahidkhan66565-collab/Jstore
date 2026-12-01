# JStore 0.2.0

An in-game store for Minecraft servers. Players browse products in a GUI and place orders; an administrator
verifies the payment and approves the order; JStore then runs the product's delivery commands from the console.
Everything is managed inside Minecraft (GUI + commands). Works for Java and Bedrock (Geyser) players because it
only uses normal chest menus - no resource pack, no ItemsAdder/Oraxen/Nexo.

> **Honest status:** the project was reviewed carefully and its SQL and helper logic were exercised, but it has
> **not been compiled with Maven or run on a real server by the author** (no Maven/Paper download was possible
> where it was written). The GitHub Actions workflow is the first real build. If it fails, send the error log.

## Features
- Store GUI: categories, products, pagination, confirmation screen, fully configurable in `menus.yml`.
- Orders saved in SQLite with statuses `PENDING`, `APPROVED`, `REJECTED`, `FAILED` and a separate delivery state.
- Admin GUI: pending / approved / rejected / failed / all orders, approve, reject, retry, product enable/disable,
  statistics, reload. Every button does something real.
- Delivery by console commands with placeholders `%player% %uuid% %order_id% %product% %category% %price%`.
- Duplicate protection: an order can be approved only once (atomic database update), delivered commands are
  recorded one by one, and interrupted deliveries become `FAILED` after a restart instead of running twice.
- Manual payment: UPI ID, optional static QR image (given as an in-game map), payment reference (UTR) per order.
  **A reference is only a note - it never approves anything.**
- Payment-provider interface for future gateways (none is implemented).
- Read-only GUIs: clicks, shift-click, drag, number keys, offhand swap, double-click, drop and creative clicks are
  all cancelled while a JStore menu is open.
- Async database access (single DB thread), prepared statements, no blocking of the main thread.

## Requirements
| Server | Java |
|---|---|
| Paper / Purpur / Pufferfish 1.21.x (and Spigot-based forks) | Java 21 |
| Minecraft 26.x servers | Java 25 |

The plugin is compiled to Java 21 bytecode, which runs on both. `api-version` is `1.21`. It uses only the standard
Bukkit API (no NMS, no Paper-only classes). Compatibility with 26.x is expected but has not been tested.
No other plugin is required. Delivery commands may call LuckPerms, EssentialsX, PlayerPoints, etc.

## Installation
1. Build the jar (see *GitHub Actions* below) and put `JStore-0.2.0.jar` into `plugins/`.
2. Start the server once. `plugins/JStore/` is created with `config.yml`, `products.yml`, `messages.yml`,
   `menus.yml` and `jstore.db`.
3. Edit `config.yml` (`payment.manual.upi-id`) and `products.yml`, then run `/jstore reload`.

## Commands
| Command | Permission | Description |
|---|---|---|
| `/store` | `jstore.use` | Open the store |
| `/storeorders` | `jstore.use` | Your own orders |
| `/storeorders [all\|pending\|approved\|rejected\|failed]` | `jstore.orders` | Everybody's orders (GUI, or text in console) |
| `/storepay <order_id> <reference>` | `jstore.use` | Attach your payment reference (UTR) to your pending order |
| `/storepay qr` | `jstore.use` | Get the payment QR code as a map |
| `/storehelp` | `jstore.use` | Help |
| `/jstore help`, `/jstore version` | `jstore.use` | Info |
| `/jstore reload` | `jstore.reload` | Reload all config files |
| `/storeadmin` | `jstore.admin` | Admin GUI |
| `/storeadmin approve <id>` | `jstore.approve` | Approve and deliver |
| `/storeadmin reject <id>` | `jstore.reject` | Reject |
| `/storeadmin retry <id>` | `jstore.approve` | Retry a `FAILED` delivery |
| `/storeadmin info <id>` | `jstore.orders` | Show one order |
| `/storeadmin add <category> <product> [price]` | `jstore.add` | Add a product (created **disabled**) |
| `/storeadmin setprice <category> <product> <price>` | `jstore.add` | Change a price |
| `/storeadmin enable\|disable <category> <product>` | `jstore.add` | Show / hide a product |

`/storepay`, `retry`, `info`, `setprice`, `enable` and `disable` are small additions needed to make the requested
features usable. Tab completion only suggests what the sender is allowed to run, and commands that a player may not
use are hidden by the command permission in `plugin.yml`.

In the admin order list: **Shift+Left-click** approves a pending order (or retries a failed one),
**Shift+Right-click** rejects. Set `admin.require-shift-click: false` for plain clicks.

## Permissions
| Permission | Default | Meaning |
|---|---|---|
| `jstore.use` | everyone | Use the store, own orders, `/storepay` |
| `jstore.orders` | op | View all orders |
| `jstore.approve` | op | Approve orders, retry deliveries, receive new-order and failure alerts |
| `jstore.reject` | op | Reject orders |
| `jstore.admin` | op | Open the admin GUI |
| `jstore.add` | op | Add / edit / enable / disable products |
| `jstore.reload` | op | Reload configuration |
| `jstore.*` | op | All of the above |

### LuckPerms setup
```
# full admin group
/lp group admin permission set jstore.* true

# only approve/reject orders
/lp group moderator permission set jstore.orders true
/lp group moderator permission set jstore.approve true
/lp group moderator permission set jstore.reject true

# a single user
/lp user Steve permission set jstore.admin true

# remove one permission again
/lp group moderator permission unset jstore.reject
```
Normal players need nothing: `jstore.use` is granted by default.
A staff member who should open the admin GUI needs `jstore.admin` plus the specific permissions for the buttons
they will use (`jstore.orders` to list orders, `jstore.approve`, `jstore.reject`, `jstore.add`, `jstore.reload`).

## Configuration guide
- `config.yml` - currency format, database file, payment (UPI ID, QR image), order limits, admin options.
- `products.yml` - categories and products (below).
- `messages.yml` - every message; colour codes `&a` and hex `&#RRGGBB`; `{placeholders}`.
- `menus.yml` - titles, rows, fillers, button slots/materials/names/lore for every menu.
- `/jstore reload` re-reads all four files. If a file has a YAML error the old configuration stays active and the
  error is shown. Invalid values (unknown material, slot outside the inventory, price 0, ...) are reported as
  warnings in the console and replaced by safe fallbacks. Database settings need a restart.

### Products
```yaml
categories:
  ranks:                      # category id (letters, digits, _ and -)
    name: "&6Ranks"
    material: DIAMOND
    slot: 11                  # slot in the main menu (optional)
    description: ["&7Permanent server ranks"]
    products:
      vip:
        name: "&aVIP Rank"
        price: 100            # always taken from this file, never from the player
        material: DIAMOND
        slot: 11              # slot in the category menu (optional), page: 1 by default
        description: ["&7Colored chat and perks"]
        delivery-commands:
          - "lp user %player% parent add vip"
          - "eco give %player% 1000"
        enabled: true
```
Products without a `slot` are placed automatically; extra products continue on the next page.

### Delivery commands
Run from the console in order when an order is approved. Examples:
```yaml
delivery-commands:
  - "lp user %player% parent add vip"          # LuckPerms
  - "eco give %player% 1000"                   # EssentialsX
  - "points give %player% 1000"                # PlayerPoints
  - "crates key give %player% vote 3"          # a crate plugin
  - "broadcast &a%player% bought %product% (order #%order_id%)"
```
- Every command, success and failure is logged with the order id.
- If a command is unknown, rejected (returns false) or throws, delivery stops, the order becomes **FAILED**,
  staff with `jstore.approve` get an alert and the console logs the reason.
- `/storeadmin retry <id>` continues **after** the commands that already succeeded.
- Limitation: Bukkit can only see whether a command was accepted. A plugin that prints an error but still reports
  success cannot be detected. Test your commands with a test order first.
- If the server stops during a delivery, that order is marked `FAILED` on the next start and a warning is logged:
  check the player (the command that was running may or may not have completed), then retry if needed.

## Payment setup (manual)
1. Set `payment.manual.upi-id` in `config.yml`.
2. Optional: put your QR image (png/jpg/gif) in `plugins/JStore/` and set `payment.manual.qr-image: "qr.png"`.
   Players get it with `/storepay qr` as a map item. (Map objects are created lazily; QR maps handed out before a
   server restart may show blank - players can just run `/storepay qr` again.)
3. Edit the wording in `messages.yml` (`payment-instructions`).
4. Flow: player confirms a purchase -> order `PENDING` -> player pays and sends `/storepay <id> <UTR>` ->
   **you verify the money in your real UPI/bank account** -> approve.

A screenshot or UTR from a player is never proof of payment, and JStore never treats it as one. Duplicate
references are refused (`payment.manual.reject-duplicate-references`).

Payment gateways: not implemented. `PaymentProvider` / `PaymentRegistry` are the extension point. A real gateway
must verify webhook signatures and keep its secret key out of `config.yml` and the logs.

## GitHub Actions build
`.github/workflows/build.yml` runs on every push (and manually under *Actions -> Build JStore -> Run workflow*):
checkout -> Java 21 -> `mvn -B clean package` -> upload artifact **JStore-jar**. A failed compile fails the run
(red cross, see the log). A second, informational job builds with Java 25.

To get the jar: open the repo in a browser -> **Actions** -> latest green run -> **Artifacts** -> `JStore-jar`
(a zip containing `JStore-0.2.0.jar`; unzip it and use the jar).

Local build: `mvn clean package` (Java 21+). Unit tests are in `src/test`; test failures are printed in the log but do
not block the jar (`testFailureIgnore` in `pom.xml`).

### Uploading from an Android phone
**Option A - Termux (keeps the folder structure, recommended)**
1. Install Termux (F-Droid), then `pkg update && pkg install git unzip`.
2. Create an empty repository on github.com (browser) and a *personal access token* (Settings -> Developer settings
   -> Tokens, scope `repo`).
3. `termux-setup-storage`, then:
   ```
   cd ~ && unzip ~/storage/downloads/JStore.zip && cd JStore
   git init && git add . && git commit -m "JStore 0.2.0"
   git branch -M main
   git remote add origin https://github.com/YOUR_USER/YOUR_REPO.git
   git push -u origin main
   ```
   Username = your GitHub name, password = the token.
4. Open the **Actions** tab; the build starts by itself.

**Option B - browser only:** Mobile browsers usually cannot upload folders. In the repo choose *Add file ->
Create new file*, type the full path (for example `src/main/java/com/jstore/JStorePlugin.java`) - GitHub creates the
folders - and paste the file content. This is slow for ~50 files, so Option A is much easier.
The repository root must contain `pom.xml`, `src/` and `.github/` directly.

## Troubleshooting
- **Build fails:** open the failed run in *Actions*, expand *Build with Maven* and copy the first `ERROR` lines.
- **"Could not load the configuration":** a YAML syntax error (usually tabs or a missing quote). The message names
  the file and line.
- **Delivery FAILED:** read the alert/console; typical causes are a missing plugin (`lp`, `eco`), a wrong command,
  or the product having no `delivery-commands`. Fix, `/jstore reload`, then `/storeadmin retry <id>`.
- **Menu button missing:** its slot is outside the inventory or two buttons share a slot - check the console warnings.
- **Players cannot see `/storeadmin`:** intended; they lack the admin permissions.
- **QR does nothing:** check `payment.manual.qr-image` and the console warning (file name, image format).
- **Names with special characters:** delivery is refused (and the order marked FAILED) if a player name contains
  characters that could break a command; only letters, digits, `_`, `.` and `-` are allowed.

## Notes
- SQLite JDBC is bundled in the jar but not relocated: its native library is tied to the `org.sqlite` class names,
  so relocating it would break it. The plugin only uses standard JDBC, so the server's own copy works as well.
- Editing products in-game (`add`, `setprice`, `enable`, GUI toggle) rewrites `products.yml`; comments may be
  reformatted. Edit the file by hand for descriptions, materials and delivery commands.
- MySQL/MariaDB: not implemented. Add a `DatabaseProvider` (connection + schema); `SqlOrderRepository` uses plain
  SQL and can be reused.
