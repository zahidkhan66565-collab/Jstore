# JStore 0.3.0

An in-game store for Minecraft servers, made by **Developer_Jahid19**.
Players browse products in a GUI and order; staff approve after checking the payment; JStore then runs the product's
delivery commands from the console. Everything is managed inside Minecraft (GUI + commands), works for Java and
Bedrock (Geyser) players because it only uses normal chest menus, and needs no resource pack and no other plugin.

> **Honest status.** The code compiles against a stand-in of the server API, the 19 database tests and the
> text/pricing tests pass against real SQLite, and a 0.2.0 database upgrades correctly. It has **not** been run on a
> real Paper server or built with Maven by the author, so the first GitHub Actions build and your first test order are
> the real tests. See *What is tested / not included* at the end.

## Features
- **Store GUI** with categories, pages, confirmation screen, sale prices and fully configurable menus.
- **Orders** with statuses `PENDING`, `APPROVED`, `REJECTED`, `FAILED`, `EXPIRED`, `CANCELLED`, `REFUNDED`;
  atomic approval (never twice), restart-safe delivery, retry, refund (with undo commands), cancel, reject reason.
- **Payment QR** drawn in-game with the exact amount and order number (dynamic UPI QR), or a static image from the
  `qr/` folder. It is a **locked map item** that disappears after 10 minutes with a warning.
- **Wallet**: top up once (staff approve), then buy instantly. Ledger, refunds to wallet, admin give/take.
- **Gifts**: pay for a product that is delivered to another player (online list or `/storegift` for offline players).
- **Coupons** with custom names (percent/fixed, uses, per player, expiry, category/product limits) and
  **creator codes** with a sales/commission report.
- **Temporary ranks** (`duration: 30d`): reminder before the end, automatic removal by your `expire-commands`.
- **Loyalty tiers**: unlock commands when a player's spending reaches an amount.
- **Product limits**: stock, limit per player, cooldown; deliver-on-join for products that need the player online.
- **Telegram approvals** (Approve/Reject buttons on your phone) and **Discord** notifications.
- Offline notifications (shown at the next join), order expiry, daily database backup, `/jstore check`,
  PlaceholderAPI placeholders, colours: `&a`, `&#RRGGBB`, `<#RRGGBB>` and `<gradient:#FF0000:#0000FF>text</gradient>`.
- Read-only GUIs (clicks, shift-click, drag, number keys, offhand swap, drop, creative clicks are all blocked while a
  JStore menu is open). Async database access, prepared statements, no blocking of the main thread.

## Requirements
| Server | Java |
|---|---|
| Paper / Purpur / Pufferfish 1.21.x (and Spigot-based forks) | Java 21 |
| Minecraft 26.x servers | Java 25 |

The plugin is compiled to Java 21 bytecode, which runs on both. `api-version` is `1.21`. No other plugin is required.
Delivery commands may call LuckPerms, EssentialsX, PlayerPoints, etc.

## Installation
1. Build the jar (see *GitHub Actions*) and put `JStore-0.3.0.jar` into `plugins/`.
2. Start the server once. `plugins/JStore/` gets `config.yml`, `messages.yml`, `menus.yml`, `secrets.yml`,
   `category/ranks.yml`, `category/currency.yml`, the `qr/` folder and `jstore.db`.
3. Set `payment.manual.upi-id` and `payee-name` in `config.yml`, edit the files in `category/`, run `/jstore reload`.
   The console prints how many categories/items loaded and every problem it found.

### Upgrading from 0.2.0
- Your orders are kept: the database is upgraded automatically and a copy is saved as `jstore.db.bak-v1`.
- `products.yml` is converted into one file per category in `plugins/JStore/category/` and kept as
  `products.yml.migrated-0.2.0`.
- Your old `config.yml`, `menus.yml` and `messages.yml` keep working but do not contain the new options. For the new
  buttons and messages, rename those three files (for example to `config-old.yml`) and restart so fresh ones are
  created, then copy your own changes into them.

## Commands
| Command | Permission | Description |
|---|---|---|
| `/store` | `jstore.use` | Open the store |
| `/storeorders` | `jstore.use` | Your orders (Shift+Right-click a pending one to cancel, or `/storeorders cancel <id>`) |
| `/storeorders all\|pending\|approved\|rejected\|failed\|expired\|cancelled\|refunded` | `jstore.orders` | All orders (GUI, text in console) |
| `/storepay <order_id> <reference>` | `jstore.use` | Send your payment reference (UTR) |
| `/storepay qr [order_id]` | `jstore.use` | Get the payment QR map (valid 10 minutes) |
| `/storegift <player> <category> <product>` | `jstore.gift` | Buy for another player (also offline players who joined before) |
| `/storecoupon <code>` / `clear` | `jstore.use` | Use a coupon on your next purchase |
| `/wallet`, `/wallet history`, `/wallet topup <amount>` | `jstore.use` | Your wallet |
| `/storehelp`, `/jstore help`, `/jstore version` | `jstore.use` | Help |
| `/jstore reload`, `/jstore check` | `jstore.reload` | Reload; `check` also lists every config problem |
| `/storeadmin` | `jstore.admin` | Admin GUI |
| `/storeadmin approve <id>` | `jstore.approve` | Approve and deliver |
| `/storeadmin reject <id> [reason]` | `jstore.reject` | Reject |
| `/storeadmin retry <id>` | `jstore.approve` | Retry a failed delivery |
| `/storeadmin refund <id> [wallet]` | `jstore.refund` | Refund, run refund commands, optionally credit the wallet |
| `/storeadmin info <id>`, `history <player>`, `subs [player]` | `jstore.orders` | Look things up |
| `/storeadmin add <category> <product> [price]` | `jstore.add` | Add a product (created disabled) |
| `/storeadmin setprice\|setsale\|enable\|disable ...` | `jstore.add` | Edit products (`setsale <cat> <prod> off` removes a sale) |
| `/storeadmin coupon create\|list\|info\|delete\|enable\|disable` | `jstore.coupon` | Coupons |
| `/storeadmin wallet <player> give\|take\|balance [amount]` | `jstore.wallet` | Wallets |

Admin order list: **Shift+Left-click** approves a pending order (or retries a failed one), **Shift+Right-click**
rejects (or refunds a delivered/failed one). `admin.require-shift-click: false` switches to plain clicks.
Players never see commands they cannot use, also not in tab completion.

## Permissions
| Permission | Default | Meaning |
|---|---|---|
| `jstore.use` | everyone | Store, own orders, wallet, coupons, QR |
| `jstore.gift` | everyone | Gifts (remove it to switch gifts off for a group) |
| `jstore.orders` | op | View all orders, history, subscriptions |
| `jstore.approve` | op | Approve, retry, receive new-order and failure alerts |
| `jstore.reject` | op | Reject orders |
| `jstore.refund` | op | Refund orders |
| `jstore.admin` | op | Admin GUI |
| `jstore.add` | op | Add/edit products |
| `jstore.coupon` | op | Manage coupons |
| `jstore.wallet` | op | Give/take wallet money |
| `jstore.reload` | op | Reload / check config |
| `jstore.*` | op | Everything |

### LuckPerms setup
```
/lp group admin permission set jstore.* true
/lp group moderator permission set jstore.orders true
/lp group moderator permission set jstore.approve true
/lp group moderator permission set jstore.reject true
/lp user Steve permission set jstore.admin true
/lp group default permission set jstore.gift false     # switch gifts off for everyone
```
Normal players need nothing: `jstore.use` and `jstore.gift` are granted by default.
For the admin GUI a staff member needs `jstore.admin` plus the permissions of the buttons they use.

## Category files (`plugins/JStore/category/<category id>.yml`)
One file per category; the file name is the category id (letters, digits, `_`, `-`). Products are inside the file.
A broken file only disables that category. See `category/ranks.yml` for every option:
```yaml
name: "<gradient:#FFAA00:#FF5555>Ranks</gradient>"
material: DIAMOND
slot: 11
products:
  vip:
    name: "&aVIP Rank"
    price: 100
    sale-price: 80              # optional: the charged price, the old price is shown struck through
    material: DIAMOND
    slot: 11                    # optional; otherwise placed automatically, extra products go to the next page
    delivery-commands:
      - "lp user %player% parent add vip"
    refund-commands:            # run by /storeadmin refund
      - "lp user %player% parent remove vip"
  vip-30d:                      # temporary rank
    price: 40
    duration: 30d
    delivery-commands: ["lp user %player% parent add vip"]
    expire-commands: ["lp user %player% parent remove vip"]
    require-online: false       # true = wait until the receiver joins
    limit-per-player: 0         # 0 = unlimited
    stock: -1                   # -1 = unlimited
    cooldown: 0                 # e.g. 1d
    giftable: true
```
Delivery placeholders: `%player%` (receiver) `%buyer%` `%uuid%` `%order_id%` `%product%` `%category%` `%price%` `%duration%`.
Loyalty tier commands also get `%tier%`.

**Delivery rules.** Commands run from the console in order. Every command is logged. If one is unknown, rejected or
throws, delivery stops, the order becomes `FAILED`, staff get an alert (and Telegram/Discord) and
`/storeadmin retry <id>` continues **after** the commands that succeeded. A plugin that prints an error but still
reports success cannot be detected, so test with a harmless command first. If the server stops mid-delivery the order
becomes `FAILED` at the next start with a warning: check the player, then retry. A player name with unsafe characters
is refused.

## Payments
**Dynamic QR (default).** With a valid `upi-id`, each order gets a UPI QR containing the exact amount and
"Order #id". The player gets it automatically as a map, holds it in hand and scans it with their phone.
The map is locked (cannot be moved, dropped, put in chests/frames/armor stands, never drops on death) and is removed
after `payment.qr.duration-seconds` (default 600) with a warning `warn-seconds` before. `/storepay qr` gives a new one.
Maps are small (128x128): if a phone cannot scan it from the hand, place nothing - stand still and move the phone
closer; the UPI ID is always shown in chat as a backup. Some UPI apps ignore the pre-filled amount, so the player
should check the amount. **Static QR:** put one image (png/jpg/gif) into `plugins/JStore/qr/`; it is detected within a
minute (no reload needed) and used when `mode: static`, or when the UPI ID is missing.

A payment reference or screenshot is **never** proof of payment. Staff must check the money in the real account before
approving. Duplicate references are refused and you can require a pattern (`reference-pattern`, e.g. 12 digits).
Payment gateways with automatic confirmation are **not** implemented (`PaymentProvider` is the extension point).

## Wallet, coupons, gifts
- Wallet: `/wallet topup 200` creates a top-up order, staff approve it, the balance is credited in the same database
  transaction. In the confirm screen "Pay with wallet" pays and delivers instantly. Refunds of wallet orders go back to
  the wallet.
- Coupons: `/storeadmin coupon create SUMMER20 percent 20 uses=100 per-player=1 expires=14d`
  (options: `category=<id>` `product=<cat/prod>` `creator=<name>` `commission=<percent>`). Players use
  `/storecoupon SUMMER20`; the discount is calculated on the server inside the order transaction, and the use is given
  back if the order is rejected, cancelled or expires. `/storeadmin coupon info <code>` shows sales and the commission
  due for creator codes.
- Gifts: the buyer pays, the receiver gets the product (`%player%`), both get a message.

## Telegram approvals and Discord
1. Telegram: talk to @BotFather, create a bot, put the token into `secrets.yml` (`telegram-bot-token`).
   Send `/start` to your bot to see your numeric id, put it into `notifications.telegram.admin-ids` in `config.yml`,
   set `notifications.telegram.enabled: true`, restart. New orders arrive with **Approve** / **Reject** buttons;
   `/pending` lists open orders. Only the listed ids can use the buttons. It only makes outgoing connections.
2. Discord: create a channel webhook, put the URL into `secrets.yml` (`discord-webhook-url`), enable it in `config.yml`.
Secrets stay in `secrets.yml` and are never logged. Do not share that file.

## PlaceholderAPI (optional)
`%jstore_wallet%`, `%jstore_wallet_formatted%`, `%jstore_pending%`.

## GitHub Actions build
`.github/workflows/build.yml` runs on every push (or *Actions -> Build JStore -> Run workflow*): checkout -> Java 21 ->
`mvn -B clean package` -> upload artifact **JStore-jar**. A failed compile fails the run. A second, informational job
builds with Java 25. Get the jar: **Actions -> latest green run -> Artifacts -> JStore-jar** (a zip with
`JStore-0.3.0.jar` inside). Unit tests run in the build; failures are printed but do not block the jar
(`testFailureIgnore` in `pom.xml`).

### Uploading from an Android phone (Termux)
```
pkg update && pkg install git unzip
termux-setup-storage
cd ~ && unzip ~/storage/downloads/JStore.zip && cd JStore
git init && git add . && git commit -m "JStore 0.3.0"
git branch -M main
git remote add origin https://github.com/YOUR_USER/YOUR_REPO.git
git push -u origin main --force
```
Username = your GitHub name, password = a personal access token with the **repo** and **workflow** scopes.
(Browser uploads cannot send folders, so Termux is the easy way.)

## Troubleshooting
- **Build fails:** open the run in *Actions*, expand *Build with Maven*, copy the first `ERROR` lines.
- **Console shows problems at startup:** they are listed in the banner; `/jstore check` lists them again.
- **Delivery FAILED:** read the alert/console (missing plugin, wrong command, no delivery-commands). Fix, reload,
  `/storeadmin retry <id>`.
- **QR does not show:** check the UPI ID (`name@bank`), `payment.qr.mode`, or the image in `qr/`; free one inventory slot.
- **Menu button missing:** its slot is outside the inventory or shared with another button (console warning).
- **Telegram silent:** token in `secrets.yml`, your id in `admin-ids`, `enabled: true`, restart.

## What is tested / not included
- Tested here: compiles (against a stand-in of the server API), 19 database tests incl. concurrent approval, wallet,
  coupons, subscriptions and the 0.2.0 upgrade (run against real SQLite), text/gradient/pricing/UPI tests.
- **Not tested on a real server:** menus and click handling, the QR map display (scannability on your phone),
  Telegram/Discord, PlaceholderAPI, Minecraft 26.x. Please report anything that looks wrong.
- **Not included (planned for a later version):** web dashboard, automatic payment confirmation through a payment
  gateway, Floodgate touch forms for Bedrock, MySQL/MariaDB (the database layer is prepared for it).
- SQLite JDBC is bundled but not relocated (its native library is tied to the `org.sqlite` class names).
- Editing products in-game rewrites that category file; comments inside it may be reformatted.
