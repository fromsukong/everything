//! Built-in table from Android package name to a timeline category.

use crate::timeline::TimelineCategory;

const SOCIAL: &[&str] = &[
    "com.facebook.katana",
    "com.facebook.lite",
    "com.instagram.android",
    "com.instagram.barcelona",
    "com.linkedin.android",
    "com.pinterest",
    "com.reddit.frontpage",
    "com.snapchat.android",
    "com.ss.android.ugc.trill",
    "com.twitter.android",
    "com.zhiliaoapp.musically",
    "org.joinmastodon.android",
    "xyz.blueskyweb.app",
];

const VIDEO: &[&str] = &[
    "com.amazon.avod.thirdpartyclient",
    "com.bstar.app",
    "com.disney.disneyplus",
    "com.google.android.youtube",
    "com.netflix.mediaclient",
    "com.viu.phone",
    "com.wbd.stream",
    "tv.twitch.android.app",
];

const CHAT: &[&str] = &[
    "com.discord",
    "com.facebook.orca",
    "com.google.android.apps.messaging",
    "com.samsung.android.messaging",
    "com.tencent.mm",
    "com.whatsapp",
    "jp.naver.line.android",
    "org.telegram.messenger",
    "org.thoughtcrime.securesms",
];

const WORK: &[&str] = &[
    "com.Slack",
    "com.github.android",
    "com.google.android.apps.docs",
    "com.google.android.apps.docs.editors.docs",
    "com.google.android.apps.docs.editors.sheets",
    "com.google.android.apps.docs.editors.slides",
    "com.google.android.apps.tachyon",
    "com.google.android.calendar",
    "com.google.android.gm",
    "com.linear",
    "com.microsoft.office.excel",
    "com.microsoft.office.outlook",
    "com.microsoft.office.powerpoint",
    "com.microsoft.office.word",
    "com.microsoft.teams",
    "md.obsidian",
    "notion.id",
    "us.zoom.videomeetings",
];

const BROWSER: &[&str] = &[
    "com.android.chrome",
    "com.brave.browser",
    "com.duckduckgo.mobile.android",
    "com.microsoft.emmx",
    "com.opera.browser",
    "com.sec.android.app.sbrowser",
    "com.vivaldi.browser",
    "org.mozilla.firefox",
];

const MAPS: &[&str] = &[
    "app.organicmaps",
    "com.google.android.apps.maps",
    "com.here.app.maps",
    "com.waze",
];

/// `Other` for packages not listed; those keep their own label on the timeline.
pub fn app_category(package: &str) -> TimelineCategory {
    let table = [
        (SOCIAL, TimelineCategory::Social),
        (VIDEO, TimelineCategory::Video),
        (CHAT, TimelineCategory::Chat),
        (WORK, TimelineCategory::Work),
        (BROWSER, TimelineCategory::Browser),
        (MAPS, TimelineCategory::Maps),
    ];
    table
        .iter()
        .find(|(packages, _)| packages.contains(&package))
        .map_or(TimelineCategory::Other, |(_, category)| *category)
}
