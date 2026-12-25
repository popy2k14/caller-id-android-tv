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
```

A room may be listed for several TVs. The order decides.

## Android

The app is available in English and German and follows the language of the phone.

1. Install `android/CallerIdForAndroidTV.apk` and grant the three permissions.
   Without "Call log" Android does not pass on the number.
2. Enter the IP address of Home Assistant as the target, and the phone name exactly as configured in Home Assistant.
3. In the Android app settings, turn off "Pause app activity if unused".

To build the APK yourself, run `KS_PASS=<your password> android/build.sh`. It creates a signing key on first use.

## Limitations

- If playback was already paused before the call, it still starts after you hang up.
- Intended for use in your home network only. Do not expose port 7676 to the internet.
- WhatsApp and other internet calls are not detected.
