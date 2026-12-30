package cn.edu.haust.campusassistant.core.push

object PushContract {
    const val PREFS_NAME = "haust_native_push_v1"
    const val SCHEDULES = "schedules_json"
    const val HIDE_FROM_RECENTS = "hide_from_recents"

    const val CHANNEL_COURSE = "haust_course"
    const val CHANNEL_EXAM = "haust_exam"
    const val CHANNEL_POWER = "haust_power"
    const val CHANNEL_DIGEST = "haust_digest"
    const val CHANNEL_CHARGERS = "haust_chargers"
    const val CHANNEL_WAKEUP_ALARM = "haust_wakeup_alarm"
    const val CHANNEL_DDL = "haust_ddl_alert"
    const val CHANNEL_CHARGE_LIVE = "haust_charge_live"
    const val CHANNEL_FOCUS = "haust_focus"

    private const val PREFIX = "cn.edu.haust.campusassistant."
    const val ACTION_FIRE_PUSH = PREFIX + "ACTION_FIRE_PUSH"
    const val ACTION_LIVE_BOUNDARY = PREFIX + "ACTION_LIVE_BOUNDARY"
    const val ACTION_LIVE_MUTE = PREFIX + "ACTION_LIVE_MUTE"
    const val ACTION_LIVE_TOGGLE_DND = PREFIX + "ACTION_LIVE_TOGGLE_DND"
    const val ACTION_BEDTIME = PREFIX + "ACTION_BEDTIME"
    const val ACTION_DAILY_NOTICE_DIGEST = PREFIX + "ACTION_DAILY_NOTICE_DIGEST"
    const val ACTION_COURSE_ALARM_FIRE = PREFIX + "ACTION_COURSE_ALARM_FIRE"
    const val ACTION_DDL_ALERT_FIRE = PREFIX + "ACTION_DDL_ALERT_FIRE"
    const val LIVE_START_OR_UPDATE = PREFIX + "LIVE_START_OR_UPDATE"
    const val LIVE_STOP = PREFIX + "LIVE_STOP"

    const val EXTRA_ID = "push_id"
    const val EXTRA_CHANNEL = "push_channel"
    const val EXTRA_TITLE = "push_title"
    const val EXTRA_BODY = "push_body"
    const val EXTRA_ROUTE = "haust_push_route"
    const val EXTRA_MUTE_KEY = "mute_key"
    const val EXTRA_SNOOZE_MINUTES = "snooze_minutes"
    const val EXTRA_LEAD_LABEL = "ddl_lead_label"
    const val BEDTIME_TRIGGER = "bedtime_trigger"

    const val LIVE_NOTIFICATION_ID = 20260901
    const val BOUNDARY_ALARM_REQ = 20260902
    const val RECOVERY_ALARM_REQ = 20260903
    const val BEDTIME_ALARM_REQ = 20260904
    const val BEDTIME_NOTIFICATION_ID = 20260905
    const val DIGEST_ALARM_REQ = 20260920
    const val DIGEST_NOTIFICATION_ID = 20260921
    const val WAKEUP_NOTIFICATION_ID = 20260930
    const val DDL_NOTIFICATION_ID = 20260940
    const val CHARGE_LIVE_NOTIFICATION_ID = 20260950
    const val CHARGE_NOTIFY_BASE_ID = 20260960
    const val TEST_NOTIFICATION_ID = 20260988
    const val GRADE_RADAR_NOTIFICATION_ID = 20260991
    const val NOTICE_KEYWORD_NOTIFICATION_ID = 20260992
    const val FOCUS_NOTIFICATION_ID = 20260993
    const val ALARM_CLOCK_SHOW_REQ = 20260999
}
