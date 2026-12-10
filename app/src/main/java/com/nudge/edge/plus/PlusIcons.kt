package com.nudge.edge.plus

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * Icons the user can pick for Nudge+ feedback (extra-button pops). The stable id stored in settings is the icon's name
 * in `Icons.Rounded` (e.g. "FlashlightOn"); an unknown id means "Default" (the icon matching the action).
 * Generated from a list checked against material-icons-extended; keep ids stable once released.
 */
object PlusIcons {
    data class Category(val name: String, val ids: List<String>)

    val categories: List<Category> = listOf(
        Category(
            "Do Not Disturb",
            listOf(
                "DoNotDisturbOn", "DoNotDisturbOff", "DoNotDisturbOnTotalSilence", "Bedtime", "BedtimeOff",
                "NotificationsOff", "NotificationsActive", "Notifications", "NotificationsPaused", "Snooze"
            )
        ),
        Category(
            "Light",
            listOf(
                "FlashlightOn", "FlashlightOff", "Highlight", "Lightbulb", "LightMode", "DarkMode", "Nightlight",
                "BrightnessHigh", "BrightnessMedium", "BrightnessLow", "BrightnessAuto", "Brightness6", "WbSunny",
                "InvertColors", "Contrast"
            )
        ),
        Category(
            "Sound",
            listOf(
                "VolumeUp", "VolumeDown", "VolumeOff", "VolumeMute", "RingVolume", "Vibration", "PhonelinkRing",
                "PhonelinkErase", "MusicNote", "MusicOff", "Headphones", "Headset", "Speaker", "SurroundSound",
                "Equalizer", "GraphicEq"
            )
        ),
        Category(
            "Media",
            listOf(
                "PlayArrow", "Pause", "PlayCircle", "PauseCircle", "Stop", "SkipNext", "SkipPrevious", "FastForward",
                "FastRewind", "Replay", "Shuffle", "Repeat", "QueueMusic", "LibraryMusic", "Podcasts", "Radio"
            )
        ),
        Category(
            "Camera",
            listOf(
                "PhotoCamera", "CameraFront", "CameraRear", "Videocam", "VideocamOff", "Photo", "PhotoLibrary",
                "Screenshot", "ScreenshotMonitor", "QrCodeScanner", "DocumentScanner", "CenterFocusStrong"
            )
        ),
        Category(
            "Voice & assistant",
            listOf(
                "Mic", "MicOff", "KeyboardVoice", "RecordVoiceOver", "Translate", "Assistant", "AutoAwesome", "SmartToy",
                "Psychology"
            )
        ),
        Category(
            "System",
            listOf(
                "Apps", "Home", "Dashboard", "Widgets", "GridView", "Menu", "Search", "Settings", "Tune", "Build",
                "Extension", "Lock", "LockOpen", "Fingerprint", "Security", "Shield", "Key", "PowerSettingsNew",
                "RestartAlt", "Refresh", "Sync", "BatteryFull", "BatteryChargingFull", "BatterySaver", "ScreenRotation",
                "ScreenLockRotation", "Fullscreen", "PictureInPicture", "Visibility", "VisibilityOff", "Accessibility",
                "TouchApp", "Gesture"
            )
        ),
        Category(
            "Connectivity",
            listOf(
                "Wifi", "WifiOff", "WifiTethering", "Bluetooth", "BluetoothDisabled", "SignalCellularAlt",
                "AirplanemodeActive", "AirplanemodeInactive", "DataUsage", "Nfc", "Cast", "ScreenShare", "Devices",
                "Watch", "LocationOn", "LocationOff"
            )
        ),
        Category(
            "Communication",
            listOf(
                "Phone", "Call", "CallEnd", "Message", "Chat", "Sms", "Email", "Send", "Contacts", "Person", "Group"
            )
        ),
        Category(
            "Time",
            listOf(
                "Alarm", "AlarmOff", "AlarmOn", "Timer", "Schedule", "Today", "Event", "HourglassEmpty"
            )
        ),
        Category(
            "Places & activity",
            listOf(
                "Map", "Navigation", "Explore", "DirectionsCar", "DirectionsWalk", "DirectionsBike", "Flight", "Work",
                "Coffee", "Restaurant", "ShoppingCart", "Wallet", "FitnessCenter", "SelfImprovement", "Spa",
                "SportsEsports", "Pets"
            )
        ),
        Category(
            "Other",
            listOf(
                "Star", "Favorite", "Bookmark", "Flag", "Label", "ThumbUp", "Mood", "Celebration", "Language", "Public",
                "Cloud", "Download", "Share", "Link", "ContentCopy", "Edit", "Delete", "Add", "Close", "Check", "Code",
                "Terminal", "BugReport", "Science", "Info", "Help", "Warning", "Shortcut", "OpenInNew", "Keyboard"
            )
        )
    )

    val ids: List<String> = categories.flatMap { it.ids }

    /** The icon for [id], or null for Default / unknown ids. */
    fun vector(id: String?): ImageVector? = id?.let { vectors[it]?.invoke() }

    fun isKnown(id: String?): Boolean = id != null && vectors.containsKey(id)

    /** "FlashlightOn" → "Flashlight on", for search and accessibility. */
    fun label(id: String): String =
        id.replace(Regex("(?<=[a-z0-9])(?=[A-Z])"), " ").lowercase().replaceFirstChar { it.uppercase() }

    /** Matches the label, the raw id and the category name. */
    fun matches(id: String, query: String): Boolean {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return true
        val category = categories.firstOrNull { id in it.ids }?.name.orEmpty().lowercase()
        return q.split(Regex("\\s+")).all { word -> label(id).lowercase().contains(word) || id.lowercase().contains(word) || category.contains(word) }
    }

    private val vectors: Map<String, () -> ImageVector> = mapOf(
        "DoNotDisturbOn" to { Icons.Rounded.DoNotDisturbOn },
        "DoNotDisturbOff" to { Icons.Rounded.DoNotDisturbOff },
        "DoNotDisturbOnTotalSilence" to { Icons.Rounded.DoNotDisturbOnTotalSilence },
        "Bedtime" to { Icons.Rounded.Bedtime },
        "BedtimeOff" to { Icons.Rounded.BedtimeOff },
        "NotificationsOff" to { Icons.Rounded.NotificationsOff },
        "NotificationsActive" to { Icons.Rounded.NotificationsActive },
        "Notifications" to { Icons.Rounded.Notifications },
        "NotificationsPaused" to { Icons.Rounded.NotificationsPaused },
        "Snooze" to { Icons.Rounded.Snooze },
        "FlashlightOn" to { Icons.Rounded.FlashlightOn },
        "FlashlightOff" to { Icons.Rounded.FlashlightOff },
        "Highlight" to { Icons.Rounded.Highlight },
        "Lightbulb" to { Icons.Rounded.Lightbulb },
        "LightMode" to { Icons.Rounded.LightMode },
        "DarkMode" to { Icons.Rounded.DarkMode },
        "Nightlight" to { Icons.Rounded.Nightlight },
        "BrightnessHigh" to { Icons.Rounded.BrightnessHigh },
        "BrightnessMedium" to { Icons.Rounded.BrightnessMedium },
        "BrightnessLow" to { Icons.Rounded.BrightnessLow },
        "BrightnessAuto" to { Icons.Rounded.BrightnessAuto },
        "Brightness6" to { Icons.Rounded.Brightness6 },
        "WbSunny" to { Icons.Rounded.WbSunny },
        "InvertColors" to { Icons.Rounded.InvertColors },
        "Contrast" to { Icons.Rounded.Contrast },
        "VolumeUp" to { Icons.Rounded.VolumeUp },
        "VolumeDown" to { Icons.Rounded.VolumeDown },
        "VolumeOff" to { Icons.Rounded.VolumeOff },
        "VolumeMute" to { Icons.Rounded.VolumeMute },
        "RingVolume" to { Icons.Rounded.RingVolume },
        "Vibration" to { Icons.Rounded.Vibration },
        "PhonelinkRing" to { Icons.Rounded.PhonelinkRing },
        "PhonelinkErase" to { Icons.Rounded.PhonelinkErase },
        "MusicNote" to { Icons.Rounded.MusicNote },
        "MusicOff" to { Icons.Rounded.MusicOff },
        "Headphones" to { Icons.Rounded.Headphones },
        "Headset" to { Icons.Rounded.Headset },
        "Speaker" to { Icons.Rounded.Speaker },
        "SurroundSound" to { Icons.Rounded.SurroundSound },
        "Equalizer" to { Icons.Rounded.Equalizer },
        "GraphicEq" to { Icons.Rounded.GraphicEq },
        "PlayArrow" to { Icons.Rounded.PlayArrow },
        "Pause" to { Icons.Rounded.Pause },
        "PlayCircle" to { Icons.Rounded.PlayCircle },
        "PauseCircle" to { Icons.Rounded.PauseCircle },
        "Stop" to { Icons.Rounded.Stop },
        "SkipNext" to { Icons.Rounded.SkipNext },
        "SkipPrevious" to { Icons.Rounded.SkipPrevious },
        "FastForward" to { Icons.Rounded.FastForward },
        "FastRewind" to { Icons.Rounded.FastRewind },
        "Replay" to { Icons.Rounded.Replay },
        "Shuffle" to { Icons.Rounded.Shuffle },
        "Repeat" to { Icons.Rounded.Repeat },
        "QueueMusic" to { Icons.Rounded.QueueMusic },
        "LibraryMusic" to { Icons.Rounded.LibraryMusic },
        "Podcasts" to { Icons.Rounded.Podcasts },
        "Radio" to { Icons.Rounded.Radio },
        "PhotoCamera" to { Icons.Rounded.PhotoCamera },
        "CameraFront" to { Icons.Rounded.CameraFront },
        "CameraRear" to { Icons.Rounded.CameraRear },
        "Videocam" to { Icons.Rounded.Videocam },
        "VideocamOff" to { Icons.Rounded.VideocamOff },
        "Photo" to { Icons.Rounded.Photo },
        "PhotoLibrary" to { Icons.Rounded.PhotoLibrary },
        "Screenshot" to { Icons.Rounded.Screenshot },
        "ScreenshotMonitor" to { Icons.Rounded.ScreenshotMonitor },
        "QrCodeScanner" to { Icons.Rounded.QrCodeScanner },
        "DocumentScanner" to { Icons.Rounded.DocumentScanner },
        "CenterFocusStrong" to { Icons.Rounded.CenterFocusStrong },
        "Mic" to { Icons.Rounded.Mic },
        "MicOff" to { Icons.Rounded.MicOff },
        "KeyboardVoice" to { Icons.Rounded.KeyboardVoice },
        "RecordVoiceOver" to { Icons.Rounded.RecordVoiceOver },
        "Translate" to { Icons.Rounded.Translate },
        "Assistant" to { Icons.Rounded.Assistant },
        "AutoAwesome" to { Icons.Rounded.AutoAwesome },
        "SmartToy" to { Icons.Rounded.SmartToy },
        "Psychology" to { Icons.Rounded.Psychology },
        "Apps" to { Icons.Rounded.Apps },
        "Home" to { Icons.Rounded.Home },
        "Dashboard" to { Icons.Rounded.Dashboard },
        "Widgets" to { Icons.Rounded.Widgets },
        "GridView" to { Icons.Rounded.GridView },
        "Menu" to { Icons.Rounded.Menu },
        "Search" to { Icons.Rounded.Search },
        "Settings" to { Icons.Rounded.Settings },
        "Tune" to { Icons.Rounded.Tune },
        "Build" to { Icons.Rounded.Build },
        "Extension" to { Icons.Rounded.Extension },
        "Lock" to { Icons.Rounded.Lock },
        "LockOpen" to { Icons.Rounded.LockOpen },
        "Fingerprint" to { Icons.Rounded.Fingerprint },
        "Security" to { Icons.Rounded.Security },
        "Shield" to { Icons.Rounded.Shield },
        "Key" to { Icons.Rounded.Key },
        "PowerSettingsNew" to { Icons.Rounded.PowerSettingsNew },
        "RestartAlt" to { Icons.Rounded.RestartAlt },
        "Refresh" to { Icons.Rounded.Refresh },
        "Sync" to { Icons.Rounded.Sync },
        "BatteryFull" to { Icons.Rounded.BatteryFull },
        "BatteryChargingFull" to { Icons.Rounded.BatteryChargingFull },
        "BatterySaver" to { Icons.Rounded.BatterySaver },
        "ScreenRotation" to { Icons.Rounded.ScreenRotation },
        "ScreenLockRotation" to { Icons.Rounded.ScreenLockRotation },
        "Fullscreen" to { Icons.Rounded.Fullscreen },
        "PictureInPicture" to { Icons.Rounded.PictureInPicture },
        "Visibility" to { Icons.Rounded.Visibility },
        "VisibilityOff" to { Icons.Rounded.VisibilityOff },
        "Accessibility" to { Icons.Rounded.Accessibility },
        "TouchApp" to { Icons.Rounded.TouchApp },
        "Gesture" to { Icons.Rounded.Gesture },
        "Wifi" to { Icons.Rounded.Wifi },
        "WifiOff" to { Icons.Rounded.WifiOff },
        "WifiTethering" to { Icons.Rounded.WifiTethering },
        "Bluetooth" to { Icons.Rounded.Bluetooth },
        "BluetoothDisabled" to { Icons.Rounded.BluetoothDisabled },
        "SignalCellularAlt" to { Icons.Rounded.SignalCellularAlt },
        "AirplanemodeActive" to { Icons.Rounded.AirplanemodeActive },
        "AirplanemodeInactive" to { Icons.Rounded.AirplanemodeInactive },
        "DataUsage" to { Icons.Rounded.DataUsage },
        "Nfc" to { Icons.Rounded.Nfc },
        "Cast" to { Icons.Rounded.Cast },
        "ScreenShare" to { Icons.Rounded.ScreenShare },
        "Devices" to { Icons.Rounded.Devices },
        "Watch" to { Icons.Rounded.Watch },
        "LocationOn" to { Icons.Rounded.LocationOn },
        "LocationOff" to { Icons.Rounded.LocationOff },
        "Phone" to { Icons.Rounded.Phone },
        "Call" to { Icons.Rounded.Call },
        "CallEnd" to { Icons.Rounded.CallEnd },
        "Message" to { Icons.Rounded.Message },
        "Chat" to { Icons.Rounded.Chat },
        "Sms" to { Icons.Rounded.Sms },
        "Email" to { Icons.Rounded.Email },
        "Send" to { Icons.Rounded.Send },
        "Contacts" to { Icons.Rounded.Contacts },
        "Person" to { Icons.Rounded.Person },
        "Group" to { Icons.Rounded.Group },
        "Alarm" to { Icons.Rounded.Alarm },
        "AlarmOff" to { Icons.Rounded.AlarmOff },
        "AlarmOn" to { Icons.Rounded.AlarmOn },
        "Timer" to { Icons.Rounded.Timer },
        "Schedule" to { Icons.Rounded.Schedule },
        "Today" to { Icons.Rounded.Today },
        "Event" to { Icons.Rounded.Event },
        "HourglassEmpty" to { Icons.Rounded.HourglassEmpty },
        "Map" to { Icons.Rounded.Map },
        "Navigation" to { Icons.Rounded.Navigation },
        "Explore" to { Icons.Rounded.Explore },
        "DirectionsCar" to { Icons.Rounded.DirectionsCar },
        "DirectionsWalk" to { Icons.Rounded.DirectionsWalk },
        "DirectionsBike" to { Icons.Rounded.DirectionsBike },
        "Flight" to { Icons.Rounded.Flight },
        "Work" to { Icons.Rounded.Work },
        "Coffee" to { Icons.Rounded.Coffee },
        "Restaurant" to { Icons.Rounded.Restaurant },
        "ShoppingCart" to { Icons.Rounded.ShoppingCart },
        "Wallet" to { Icons.Rounded.Wallet },
        "FitnessCenter" to { Icons.Rounded.FitnessCenter },
        "SelfImprovement" to { Icons.Rounded.SelfImprovement },
        "Spa" to { Icons.Rounded.Spa },
        "SportsEsports" to { Icons.Rounded.SportsEsports },
        "Pets" to { Icons.Rounded.Pets },
        "Star" to { Icons.Rounded.Star },
        "Favorite" to { Icons.Rounded.Favorite },
        "Bookmark" to { Icons.Rounded.Bookmark },
        "Flag" to { Icons.Rounded.Flag },
        "Label" to { Icons.Rounded.Label },
        "ThumbUp" to { Icons.Rounded.ThumbUp },
        "Mood" to { Icons.Rounded.Mood },
        "Celebration" to { Icons.Rounded.Celebration },
        "Language" to { Icons.Rounded.Language },
        "Public" to { Icons.Rounded.Public },
        "Cloud" to { Icons.Rounded.Cloud },
        "Download" to { Icons.Rounded.Download },
        "Share" to { Icons.Rounded.Share },
        "Link" to { Icons.Rounded.Link },
        "ContentCopy" to { Icons.Rounded.ContentCopy },
        "Edit" to { Icons.Rounded.Edit },
        "Delete" to { Icons.Rounded.Delete },
        "Add" to { Icons.Rounded.Add },
        "Close" to { Icons.Rounded.Close },
        "Check" to { Icons.Rounded.Check },
        "Code" to { Icons.Rounded.Code },
        "Terminal" to { Icons.Rounded.Terminal },
        "BugReport" to { Icons.Rounded.BugReport },
        "Science" to { Icons.Rounded.Science },
        "Info" to { Icons.Rounded.Info },
        "Help" to { Icons.Rounded.Help },
        "Warning" to { Icons.Rounded.Warning },
        "Shortcut" to { Icons.Rounded.Shortcut },
        "OpenInNew" to { Icons.Rounded.OpenInNew },
        "Keyboard" to { Icons.Rounded.Keyboard }
    )
}
