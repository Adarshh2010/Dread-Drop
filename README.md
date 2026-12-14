# Dread Drop for Android

Install the APK on Android 8.1 or newer. Open **Dread Drop**, allow notifications, and tap **Finish alarm setup** if it appears. Enable **Alarms & reminders** to schedule background reminders with Android’s alarm-clock scheduler and allow **Full-screen alarms** if your phone provides that setting. Android may show a notification while the phone is unlocked. Tap it to answer. **Test alarm** previews the artwork, sound and typing without affecting your totals.

Your starting target is 10 whole glasses, 300 mL each. New alarms start from 11 AM to 9 PM in your phone's local time. Edit **Start** and **End** under Reminders for school. Smart pacing adapts to your remaining water and time in your window. You can pick a fixed interval or pause future alarms between alerts.

**Log earlier mL** takes a whole number and adds that exact amount to your total. The glass count always uses whole glasses. This entry is available between alarms. During an alarm, settings changes and manual logging are disabled in the app. Type lowercase `yes` or `no` and press Done. A yes logs 300 mL. A no marks a missed glass and schedules a 15-minute follow-up when it falls within your reminder window. The test alarm uses the same background playback without changing your water total.

Playback uses a foreground service and your phone's alarm volume. Home hides the screen while the service keeps playing. Reopen Dread Drop or tap its notification to answer. The audio cycle opens with an offline spoken prompt when an English voice is installed, then the haunted music enters at 4.55 seconds. The 13-second cycle repeats with no app timer. Android retains its system controls. If Android blocks starting the service from the background, the repeating notification cue is the fallback until you open the prompt.

## Completed days and daily check-ins

The alarm rotates through 24 motivational quotes. The dashboard shows a rotating daily check-in with a prompt about thirst, focus, or your routine. Log how you felt if you want. Completed days shows whole-glass totals, completion, and optional check-ins for the last 30 days. The app stores these locally. It tracks your custom water goal. Hydration needs vary and food and other drinks also contribute to total water.

[CDC guidance on water and healthier drinks](https://www.cdc.gov/healthy-weight-growth/water-healthy-drinks/)

## Artwork & Audio

The launcher mark uses the [Glass Water](https://lucide.dev/icons/glass-water) and [Skull](https://lucide.dev/icons/skull) icons from Lucide. The dashboard uses Glass Water and notifications use [Droplet](https://lucide.dev/icons/droplet). These are adapted from the original SVGs in `artwork/`. The [ISC license](https://lucide.dev/license) is included in `assets/third-party-notices.txt`.

The alarm rotates through historical macabre engravings from the Wellcome Collection on Wikimedia Commons (D. M. Bonaveri c. 1670, *Allegory of death; skeleton* c. 1600, and *A man, half human and half skeleton*, CC BY 4.0). Haunted alarm audio uses real recordings from Wikimedia Commons: *Classic Horror 3* and *Come Play with Me* by Kevin MacLeod (CC BY 3.0), *Knocking on wood or door* and *Door handle creaking* (Public Domain), and *Synthetic bell sound*, *Clock (tic tac)*, and *Howling wind* (CC0). Full notices are bundled in `assets/third-party-notices.txt`.

## Build

The project uses the Android SDK directly and has no service account or third-party dependencies. Set `ANDROID_SDK_ROOT` with Platform 35 and Build Tools 36.0.0, `JAVA_HOME` to a JDK, and `WATER_SIGNING_KEY` to an Android debug keystore. Run `./build.sh`. The script runs the water-tracking and reminder-state checks and writes the signed APK under `build`. Use the same signing key to update an existing install.
