# Caller ID for Android TV

Shows incoming phone calls with name and contact photo on the TV in the room where the phone currently is,
and pauses playback there. Playback resumes after you hang up.

It consists of two parts:

- `android/`: a small app for the phone. It reports ringing, answering and hanging up.
- `caller_id_android_tv/`: an app (add-on) for Home Assistant. It picks the TV, shows the call and handles pause and play.

## Requirements

- Home Assistant OS or Supervised
- Android TV with the app "Notifications for Android TV"
- one `media_player` per TV that supports pause and play (e.g. from the "Android TV Remote" integration)
- one sensor per phone whose state is the room name (e.g. from Bermuda)

## Home Assistant

1. Add this repository to the app store: `https://github.com/popy2k14/caller-id-android-tv`
2. Install "Caller ID for Android TV", enter your phones and TVs, then start it.

Example configuration:

```yaml
phones:
  - name: Alice                          # must match the phone name set in the Android app
    room_sensor: sensor.alice_room       # its state is the current room
    fallback_sensor: binary_sensor.alice_bed   # optional: while the room is unknown and this sensor is on ...
    fallback_room: Bedroom                     # ... this room is used
tvs:                                     # the first TV that is on and matches the room is used
  - name: Kitchen
    ip: 192.168.1.10
    player: media_player.tv_kitchen
    rooms: Kitchen
  - name: Living room
    ip: 192.168.1.11
    player: media_player.tv_living_room
    rooms: Living room, Dining room, Kitchen   # separate rooms with commas
pause: on_ring                           # on_ring, on_answer or never
resume: true                             # press play after the call, only if this app paused
display_seconds: 15                      # how long the call is shown (3 to 60)
message: is calling {phone}              # text below the caller's name
password: "choose-a-long-password"       # optional, see below
```

A room may be listed for several TVs. The order decides.

### Password (optional)

With a password, the phones encrypt their reports (AES-256-GCM), and Home Assistant rejects forged, repeated and
unencrypted ones. Use 16 or more random characters and enter the same password in the Android app on every phone.
Phone and Home Assistant need roughly the same time (within one minute).

The password protects the way from the phone to Home Assistant, not from Home Assistant to the TV.

To switch over without interruption: update the Home Assistant app, then the Android app on all phones,
then set the password everywhere.

## Android

The app is available in English and German and follows the language of the phone.

1. Install `android/CallerIdForAndroidTV.apk` and grant the three permissions.
   Without "Call log" Android does not pass on the number.
   Also tap "Allow background use", otherwise calls can get lost while the phone is idle.
2. Enter the IP address of Home Assistant as the target, the phone name exactly as configured
   in Home Assistant, and the password if you set one.
3. In the Android app settings, turn off "Pause app activity if unused".

### WhatsApp calls

The standard APK also pauses the TV for WhatsApp calls, but Android does not pass on who is calling.

`android/CallerIdForAndroidTV-WhatsApp.apk` shows name and photo as well. For this it needs access to notifications.
Android then lets the app read all notifications, but it only looks at WhatsApp call notifications.
You can switch between the two APKs at any time, the settings are kept.

**1. Install with adb.** Google Play Protect refuses to install downloaded apps with this access, without offering
"Install anyway". Installing from a computer works:

1. Install the [Android SDK Platform Tools](https://developer.android.com/tools/releases/platform-tools) on the computer.
2. On the phone, turn on **USB debugging** in the **Developer options** and connect it by USB.
3. Run this command and confirm the prompt on the phone:

   ```
   adb install -r CallerIdForAndroidTV-WhatsApp.apk
   ```

4. Turn USB debugging off again if you do not need it.

**2. Allow restricted settings** (Android 13 and newer). Android blocks notification access for apps that were not
installed from an app store:

1. In the app, tap **Allow notification access (WhatsApp)** and try to turn it on. Android shows that the setting is
   restricted. The option in step 4 may only appear after this.
2. Open the phone's **Settings** and tap **Apps**.
3. Tap **Caller ID for Android TV**. If it is not listed, tap **See all apps** first.
4. Tap **More** (the three dots) and then **Allow restricted settings**.
5. Follow the on-screen instructions.

See also the [Google help page about restricted settings](https://support.google.com/android/answer/12623953).
Google recommends this only for apps whose developer you trust.

**3. Allow notification access.** Tap **Allow notification access (WhatsApp)** in the app again and turn it on.
The app then shows a check mark next to "Notification access".

### Building

To build the APKs yourself, run `KS_PASS=<your password> android/build.sh`. It creates a signing key on first use.

## Limitations

- If playback was already paused before the call, it still starts after you hang up.
- Intended for use in your home network only. Do not expose port 7676 to the internet.
- Of the internet calls, only WhatsApp has been tested.
- Reports are only sent over Wi-Fi. A phone on mobile data sends nothing.
