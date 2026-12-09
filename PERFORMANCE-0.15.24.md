# Home performance update
- Remember recent/mix/shelf transformations and stable shelf keys; suppress duplicate lazy keys.
- Keep recent database flow stable and collect Home flows with lifecycle awareness; observe only relevant settings.
- Preserve carousel position on mix refresh; remove Home shelf placement animations to avoid moving content during refresh.
- Suspend moving cover playback during vertical or horizontal scrolling; wait 350 ms before restarting; replace expensive poster background blur with a gradient. Moving covers remain available when idle.
- Defer collapsing toolbar offset reads to the graphics phase instead of reading in TabPage composition.
- Existing player, DSP and refresh-rate policy unchanged.

Validation: source review and archive integrity only. Android SDK/Gradle dependencies unavailable in this environment. No APK compilation, runtime benchmark or 144 FPS guarantee. Verify Home scrolling, tab return, mix updates, moving covers, pull-to-refresh and playback on device. Use Perfetto or adb shell dumpsys gfxinfo com.gaganatha.harmon framestats to measure frame timing.
