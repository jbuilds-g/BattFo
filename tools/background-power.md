# Measuring background monitoring on a phone

Use the same build on a comfortably cool, unplugged phone with wireless ADB. Stop if Android shows a thermal warning or the phone feels hot. Keep network conditions, device settings, starting charge and room temperature similar. Avoid other active workloads.

1. Open BattFo and turn background monitoring off. Run `tools/measure-background.sh off 60` from the host. The script puts the screen to sleep and records readings at both ends.
2. Enable monitoring and repeat with `tools/measure-background.sh on 60`. Allow the device to cool between runs. Repeat in reverse order.
3. Compare the drop in charge counter (µAh) divided by elapsed hours across trials. If the device omits the counter, use percentage points per hour and longer trials. Compare battery temperature (tenths of a degree Celsius) at both endpoints and BattFo UID CPU deltas from the two batterystats files. Check for resets or a reboot before interpreting deltas. Endpoints cannot establish peak temperature. These are whole-phone drain measurements and package CPU statistics.
4. To check monitoring with alerts blocked, repeat the on trial with notifications disabled in Android Settings. Restore the original settings after testing.
