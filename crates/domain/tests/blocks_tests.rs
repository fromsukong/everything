use chrono::{Duration, NaiveDate};
use everything_domain::{
    BlockRepeatRule, PlanBlockSeries, expand_block_series, expand_blocks, normalize_block_bounds,
    parse_iso_date,
};
use std::collections::HashSet;

fn d(s: &str) -> Result<NaiveDate, String> {
    parse_iso_date(s)
}

fn series(
    id: &str,
    start_iso: &str,
    end_iso: &str,
    repeat: Option<BlockRepeatRule>,
    skips: &[&str],
) -> PlanBlockSeries {
    PlanBlockSeries {
        id: id.to_string(),
        title: format!("Block {id}"),
        task_id: None,
        para_item_id: None,
        start_iso: start_iso.to_string(),
        end_iso: end_iso.to_string(),
        repeat,
        repeat_until: None,
        rev: 1,
        skipped_dates: skips
            .iter()
            .map(|s| (*s).to_string())
            .collect::<HashSet<_>>(),
        people: Vec::new(),
        place: None,
        removed_at: None,
    }
}

#[test]
fn normalize_bounds_converts_offsets_and_validates_duration() -> Result<(), String> {
    let (s, e) = normalize_block_bounds("2027-01-10T02:00:00Z", "2027-01-10T03:30:00Z")?;
    assert_eq!(s, "2027-01-10T09:00:00+07:00");
    assert_eq!(e, "2027-01-10T10:30:00+07:00");

    let (s2, e2) =
        normalize_block_bounds("2027-01-09T19:00:00-05:00", "2027-01-10T08:00:00+07:00")?;
    assert_eq!(s2, "2027-01-10T07:00:00+07:00");
    assert_eq!(e2, "2027-01-10T08:00:00+07:00");

    // Exactly 24h allowed.
    assert!(
        normalize_block_bounds("2027-01-10T09:00:00+07:00", "2027-01-11T09:00:00+07:00").is_ok()
    );
    // Over 24h rejected.
    assert!(
        normalize_block_bounds("2027-01-10T09:00:00+07:00", "2027-01-11T09:00:01+07:00").is_err()
    );
    // End <= start rejected.
    assert!(
        normalize_block_bounds("2027-01-10T09:00:00+07:00", "2027-01-10T09:00:00+07:00").is_err()
    );
    assert!(
        normalize_block_bounds("2027-01-10T09:00:00.500Z", "2027-01-10T09:00:00.900Z").is_err()
    );
    Ok(())
}

#[test]
fn weekdays_repeat_skips_weekend_and_respects_first_date() -> Result<(), String> {
    // 2027-01-08 is Friday, 09 Sat, 10 Sun, 11 Mon, 12 Tue.
    let block = series(
        "wd",
        "2027-01-08T09:00:00+07:00",
        "2027-01-08T10:00:00+07:00",
        Some(BlockRepeatRule::Weekdays),
        &[],
    );
    let occs = expand_block_series(&block, d("2027-01-07")?, d("2027-01-12")?)?;
    let dates: Vec<&str> = occs.iter().map(|o| o.date.as_str()).collect();
    assert_eq!(dates, vec!["2027-01-08", "2027-01-11", "2027-01-12"]);
    assert_eq!(occs[1].start_iso, "2027-01-11T09:00:00+07:00");
    assert_eq!(occs[1].end_iso, "2027-01-11T10:00:00+07:00");

    // Starting on a Saturday skips Sat/Sun and starts on Monday.
    let sat_block = series(
        "wd-sat",
        "2027-01-09T09:00:00+07:00",
        "2027-01-09T10:00:00+07:00",
        Some(BlockRepeatRule::Weekdays),
        &[],
    );
    let sat_occs = expand_block_series(&sat_block, d("2027-01-08")?, d("2027-01-12")?)?;
    let sat_dates: Vec<&str> = sat_occs.iter().map(|o| o.date.as_str()).collect();
    assert_eq!(sat_dates, vec!["2027-01-11", "2027-01-12"]);
    Ok(())
}

#[test]
fn weekly_repeat_and_skips() -> Result<(), String> {
    // 2027-01-04 is Monday.
    let block = series(
        "wk",
        "2027-01-04T14:00:00+07:00",
        "2027-01-04T15:30:00+07:00",
        Some(BlockRepeatRule::Weekly),
        &["2027-01-11"],
    );
    let occs = expand_block_series(&block, d("2027-01-01")?, d("2027-01-25")?)?;
    let dates: Vec<&str> = occs.iter().map(|o| o.date.as_str()).collect();
    assert_eq!(dates, vec!["2027-01-04", "2027-01-18", "2027-01-25"]);
    assert_eq!(occs[2].start_iso, "2027-01-25T14:00:00+07:00");
    assert_eq!(occs[2].end_iso, "2027-01-25T15:30:00+07:00");
    assert_eq!(occs[2].series_start_iso, "2027-01-04T14:00:00+07:00");
    Ok(())
}

#[test]
fn overnight_block_non_repeating_and_repeating_with_skip() -> Result<(), String> {
    // Non-repeating overnight: Jan 10 22:00 -> Jan 11 02:00.
    let one_off = series(
        "ov-1",
        "2027-01-10T22:00:00+07:00",
        "2027-01-11T02:00:00+07:00",
        None,
        &[],
    );
    // Visible on Jan 10 with date Jan 10.
    let jan10 = expand_block_series(&one_off, d("2027-01-10")?, d("2027-01-10")?)?;
    assert_eq!(jan10.len(), 1);
    assert_eq!(jan10[0].date, "2027-01-10");
    assert_eq!(jan10[0].series_start_iso, "2027-01-10T22:00:00+07:00");
    // Visible on Jan 11 with date Jan 10 (local start date).
    let jan11 = expand_block_series(&one_off, d("2027-01-11")?, d("2027-01-11")?)?;
    assert_eq!(jan11.len(), 1);
    assert_eq!(jan11[0].date, "2027-01-10");
    assert_eq!(jan11[0].series_start_iso, "2027-01-10T22:00:00+07:00");
    // Spanning both days still appears once.
    let both = expand_block_series(&one_off, d("2027-01-10")?, d("2027-01-11")?)?;
    assert_eq!(both.len(), 1);
    // Not visible on Jan 12 or Jan 09.
    assert!(expand_block_series(&one_off, d("2027-01-09")?, d("2027-01-09")?)?.is_empty());
    assert!(expand_block_series(&one_off, d("2027-01-12")?, d("2027-01-12")?)?.is_empty());

    // Repeating daily overnight starting Jan 10, with Jan 10 skipped.
    let rep = series(
        "ov-rep",
        "2027-01-10T22:00:00+07:00",
        "2027-01-11T02:00:00+07:00",
        Some(BlockRepeatRule::Daily),
        &["2027-01-10"],
    );
    let occs = expand_block_series(&rep, d("2027-01-11")?, d("2027-01-12")?)?;
    assert_eq!(occs.len(), 2);
    assert_eq!(occs[0].date, "2027-01-11");
    assert_eq!(occs[0].start_iso, "2027-01-11T22:00:00+07:00");
    assert_eq!(occs[0].end_iso, "2027-01-12T02:00:00+07:00");
    assert_eq!(occs[0].series_start_iso, "2027-01-10T22:00:00+07:00");
    assert_eq!(occs[1].date, "2027-01-12");
    assert_eq!(occs[1].series_start_iso, "2027-01-10T22:00:00+07:00");

    // When Jan 11 is NOT skipped, querying Jan 12 includes Jan 11's tail and Jan 12's start.
    let occs_jan12 = expand_block_series(&rep, d("2027-01-12")?, d("2027-01-12")?)?;
    let dates12: Vec<&str> = occs_jan12.iter().map(|o| o.date.as_str()).collect();
    assert_eq!(dates12, vec!["2027-01-11", "2027-01-12"]);
    Ok(())
}

#[test]
fn range_edges_exact_midnight_and_62_day_limit_and_sort() -> Result<(), String> {
    // Ends exactly at midnight starting Jan 11 -> does not overlap Jan 11.
    let midnight_end = series(
        "mid",
        "2027-01-10T20:00:00+07:00",
        "2027-01-11T00:00:00+07:00",
        None,
        &[],
    );
    assert!(expand_block_series(&midnight_end, d("2027-01-11")?, d("2027-01-11")?)?.is_empty());
    assert_eq!(
        expand_block_series(&midnight_end, d("2027-01-10")?, d("2027-01-10")?)?.len(),
        1
    );

    let early = series(
        "b",
        "2027-01-10T08:00:00+07:00",
        "2027-01-10T09:00:00+07:00",
        None,
        &[],
    );
    let late = series(
        "a",
        "2027-01-10T10:00:00+07:00",
        "2027-01-10T11:00:00+07:00",
        None,
        &[],
    );
    let from = d("2027-01-01")?;
    let to_62 = from + Duration::days(61);
    let to_63 = from + Duration::days(62);
    let sorted = expand_blocks(&[late.clone(), early.clone()], from, to_62)?;
    assert_eq!(sorted.len(), 2);
    assert_eq!(sorted[0].id, "b");
    assert_eq!(sorted[1].id, "a");

    // 63 inclusive days rejected.
    assert!(expand_blocks(&[early], from, to_63).is_err());
    // to < from rejected.
    assert!(expand_blocks(&[], d("2027-01-02")?, d("2027-01-01")?).is_err());
    Ok(())
}

#[test]
fn repeat_until_cuts_after_date_but_keeps_overnight_started_on_repeat_until() -> Result<(), String>
{
    let mut night = series(
        "overnight",
        "2027-01-10T23:00:00+07:00",
        "2027-01-11T01:00:00+07:00",
        Some(BlockRepeatRule::Daily),
        &[],
    );
    night.repeat_until = Some("2027-01-12".to_string());
    let occs = expand_block_series(&night, d("2027-01-10")?, d("2027-01-15")?)?;
    assert_eq!(occs.len(), 3);
    assert_eq!(occs[2].date, "2027-01-12");
    assert_eq!(occs[2].end_iso, "2027-01-13T01:00:00+07:00");
    // Viewing 2027-01-13 still shows the tail of the 2027-01-12 overnight block, nothing starting on 13.
    let tail = expand_block_series(&night, d("2027-01-13")?, d("2027-01-13")?)?;
    assert_eq!(tail.len(), 1);
    assert_eq!(tail[0].date, "2027-01-12");
    // Viewing 2027-01-14+ is empty.
    assert!(expand_block_series(&night, d("2027-01-14")?, d("2027-01-15")?)?.is_empty());
    Ok(())
}
