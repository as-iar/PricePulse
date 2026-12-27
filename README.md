# PricePulse

An Android app that tracks prices on Amazon, Flipkart and Myntra and tells you when they drop.

<img src="screenshots/list.png" alt="Tracked products with prices and discounts" height="560"> <img src="screenshots/history.png" alt="Price history of one product" height="560">

The products and prices shown are samples.

- Add a product by pasting its link, with an optional target price.
- Alerts for price drops and target hits. Price rises and changes of 5% or more can be switched on too.
- Price history for every product, with its lowest and highest price.
- Pick the price yourself when the app can't spot it on the page.
- Backup and restore your products and alerts as a file.

There is no account or server. The phone reads each product page itself, in the background, at the interval you choose, and everything stays on the device.

## Build

Needs JDK 17 and the Android SDK. Runs on Android 8.0 and up.

```sh
./gradlew testDebugUnitTest   # page parsing and alert rules
./gradlew installDebug        # phone connected with USB debugging on
```

## How it works

| File | Job |
|---|---|
| `Scraper.kt` | Follows short links, removes tracking from URLs, reads the title, price and MRP |
| `Tracker.kt` | Stores products, runs the background checks (WorkManager), sends alerts |
| `MainActivity.kt`, `Settings.kt`, `Theme.kt` | Jetpack Compose interface |

## Limits

Prices are read from the store's public pages, so a page redesign can break a store until `Scraper.kt` is updated, and a store may sometimes block a check. Not affiliated with any of the stores.
