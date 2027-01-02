use chrono::NaiveDate;
use everything_domain::{LifePeriods, ProfileView, compute_life_periods};

type TestResult = Result<(), String>;

fn d(s: &str) -> NaiveDate {
    NaiveDate::parse_from_str(s, "%Y-%m-%d").unwrap_or(NaiveDate::MIN)
}

fn periods(birth: NaiveDate, today: NaiveDate) -> Result<LifePeriods, String> {
    compute_life_periods(birth, today)
        .ok_or_else(|| format!("expected Some periods for {birth} on {today}"))
}

fn assert_contiguous_upcoming(birth: NaiveDate, today: NaiveDate) -> TestResult {
    let p = periods(birth, today)?;
    assert_eq!(p.upcoming.len(), 5);
    assert_eq!(p.upcoming[0].age, p.age);
    assert_eq!(p.upcoming[0].number, p.current.number);
    assert_eq!(p.upcoming[0].start, p.current.start);
    assert_eq!(p.upcoming[0].end, p.current.end);
    for w in p.upcoming.windows(2) {
        let end = d(&w[0].end);
        let next_start = d(&w[1].start);
        assert_eq!(
            end.succ_opt(),
            Some(next_start),
            "gap or overlap between {:?} and {:?}",
            w[0],
            w[1]
        );
        let expected_next_num = if w[0].number == 4 { 1 } else { w[0].number + 1 };
        let expected_next_age = if w[0].number == 4 {
            w[0].age + 1
        } else {
            w[0].age
        };
        assert_eq!(w[1].number, expected_next_num);
        assert_eq!(w[1].age, expected_next_age);
    }
    Ok(())
}

#[test]
fn returns_none_before_birth_date_and_starts_at_age_zero_on_birthday() -> TestResult {
    let birth = d("2000-03-15");
    assert_eq!(compute_life_periods(birth, d("2000-03-14")), None);

    let p = periods(birth, birth)?;
    assert_eq!(p.age, 0);
    assert_eq!(p.year.start, "2000-03-15");
    assert_eq!(p.year.end, "2001-03-14");
    assert_eq!(p.current.number, 1);
    assert_eq!(p.current.start, "2000-03-15");
    assert_eq!(p.current.end, "2000-06-14");
    assert_contiguous_upcoming(birth, birth)?;
    Ok(())
}

#[test]
fn regular_birthday_first_and_last_days_of_quarters_and_year() -> TestResult {
    let birth = d("2000-03-15");

    // Last day of age 25, Q4.
    let last_day_year = periods(birth, d("2026-03-14"))?;
    assert_eq!(last_day_year.age, 25);
    assert_eq!(last_day_year.year.start, "2025-03-15");
    assert_eq!(last_day_year.year.end, "2026-03-14");
    assert_eq!(last_day_year.current.number, 4);
    assert_eq!(last_day_year.current.start, "2025-12-15");
    assert_eq!(last_day_year.current.end, "2026-03-14");

    // Exact birthday: first day of age 26, Q1.
    let bday = periods(birth, d("2026-03-15"))?;
    assert_eq!(bday.age, 26);
    assert_eq!(bday.year.start, "2026-03-15");
    assert_eq!(bday.year.end, "2027-03-14");
    assert_eq!(bday.current.number, 1);
    assert_eq!(bday.current.start, "2026-03-15");
    assert_eq!(bday.current.end, "2026-06-14");
    assert_eq!(bday.upcoming.len(), 5);
    assert_eq!(bday.upcoming[4].age, 27);
    assert_eq!(bday.upcoming[4].number, 1);
    assert_eq!(bday.upcoming[4].start, "2027-03-15");
    assert_eq!(bday.upcoming[4].end, "2027-06-14");
    Ok(())
}

#[test]
fn birthday_on_31st_computes_each_boundary_from_birth_day() -> TestResult {
    let birth = d("2000-08-31");
    let p = periods(birth, d("2026-08-31"))?;
    assert_eq!(p.age, 26);
    assert_eq!(p.year.start, "2026-08-31");
    assert_eq!(p.year.end, "2027-08-30");
    // Q1: Aug 31 -> Nov 30 (Nov has no 31st -> Q2 starts Dec 1)
    assert_eq!(p.upcoming[0].start, "2026-08-31");
    assert_eq!(p.upcoming[0].end, "2026-11-30");
    // Q2: Dec 1 -> Feb 28 (Feb has no 31st -> Q3 starts Mar 1)
    assert_eq!(p.upcoming[1].start, "2026-12-01");
    assert_eq!(p.upcoming[1].end, "2027-02-28");
    // Q3: Mar 1 -> May 30 (May HAS 31st -> Q4 starts May 31, NOT Jun 1!)
    assert_eq!(p.upcoming[2].start, "2027-03-01");
    assert_eq!(p.upcoming[2].end, "2027-05-30");
    // Q4: May 31 -> Aug 30
    assert_eq!(p.upcoming[3].start, "2027-05-31");
    assert_eq!(p.upcoming[3].end, "2027-08-30");
    // Next Q1: Aug 31 -> Nov 30
    assert_eq!(p.upcoming[4].start, "2027-08-31");
    assert_eq!(p.upcoming[4].end, "2027-11-30");
    assert_contiguous_upcoming(birth, d("2026-08-31"))?;
    assert_contiguous_upcoming(birth, d("2027-02-28"))?;
    assert_contiguous_upcoming(birth, d("2027-03-01"))?;

    // Dec 31 rolls over into next calendar year cleanly.
    let dec31 = d("2000-12-31");
    let p_dec = periods(dec31, d("2026-12-31"))?;
    assert_eq!(p_dec.upcoming[0].start, "2026-12-31");
    assert_eq!(p_dec.upcoming[0].end, "2027-03-30");
    assert_eq!(p_dec.upcoming[1].start, "2027-03-31");
    assert_eq!(p_dec.upcoming[1].end, "2027-06-30");
    assert_eq!(p_dec.upcoming[2].start, "2027-07-01");
    assert_eq!(p_dec.upcoming[2].end, "2027-09-30");
    assert_eq!(p_dec.upcoming[3].start, "2027-10-01");
    assert_eq!(p_dec.upcoming[3].end, "2027-12-30");
    assert_contiguous_upcoming(dec31, d("2027-07-01"))?;
    Ok(())
}

#[test]
fn birthday_on_30th_and_29th_across_leap_and_non_leap_years() -> TestResult {
    // 30th: Feb never has 30 days, always shifts to Mar 1; May/Aug/Nov keep the 30th.
    let b30 = d("2000-05-30");
    let p30 = periods(b30, d("2027-02-28"))?;
    assert_eq!(p30.age, 26);
    assert_eq!(p30.current.number, 3);
    assert_eq!(p30.current.start, "2026-11-30");
    assert_eq!(p30.current.end, "2027-02-28");
    assert_eq!(p30.upcoming[1].start, "2027-03-01");
    assert_eq!(p30.upcoming[1].end, "2027-05-29");
    assert_contiguous_upcoming(b30, d("2027-02-28"))?;

    // Leap year Feb has 29 days, so 30th still shifts to Mar 1.
    let p30_leap = periods(b30, d("2028-02-29"))?;
    assert_eq!(p30_leap.current.number, 3);
    assert_eq!(p30_leap.current.end, "2028-02-29");
    assert_eq!(p30_leap.upcoming[1].start, "2028-03-01");
    assert_contiguous_upcoming(b30, d("2028-02-29"))?;

    // 29th in November: non-leap Feb shifts to Mar 1; leap Feb lands on Feb 29.
    let b29 = d("2000-11-29");
    let p29_non = periods(b29, d("2026-11-29"))?;
    assert_eq!(p29_non.upcoming[0].end, "2027-02-28");
    assert_eq!(p29_non.upcoming[1].start, "2027-03-01");
    assert_eq!(p29_non.upcoming[1].end, "2027-05-28");
    assert_eq!(p29_non.upcoming[2].start, "2027-05-29");
    assert_contiguous_upcoming(b29, d("2027-03-01"))?;

    let p29_leap = periods(b29, d("2027-11-29"))?;
    assert_eq!(p29_leap.upcoming[0].end, "2028-02-28");
    assert_eq!(p29_leap.upcoming[1].start, "2028-02-29");
    assert_eq!(p29_leap.upcoming[1].end, "2028-05-28");
    assert_contiguous_upcoming(b29, d("2028-02-29"))?;
    Ok(())
}

#[test]
fn leap_day_birthday_2004_02_29_across_non_leap_and_leap_years() -> TestResult {
    let birth = d("2004-02-29");

    // Non-leap 2005: Feb 28 is still age 0 Q4; Mar 1 starts age 1 Q1.
    let last_0 = periods(birth, d("2005-02-28"))?;
    assert_eq!(last_0.age, 0);
    assert_eq!(last_0.year.start, "2004-02-29");
    assert_eq!(last_0.year.end, "2005-02-28");
    assert_eq!(last_0.current.number, 4);
    assert_eq!(last_0.current.start, "2004-11-29");
    assert_eq!(last_0.current.end, "2005-02-28");

    let first_1 = periods(birth, d("2005-03-01"))?;
    assert_eq!(first_1.age, 1);
    assert_eq!(first_1.year.start, "2005-03-01");
    assert_eq!(first_1.year.end, "2006-02-28");
    assert_eq!(first_1.upcoming[0].start, "2005-03-01");
    assert_eq!(first_1.upcoming[0].end, "2005-05-28");
    assert_eq!(first_1.upcoming[1].start, "2005-05-29");
    assert_contiguous_upcoming(birth, d("2005-03-01"))?;

    // Transition into leap year 2008: Feb 28 is age 3 Q4; Feb 29 is age 4 Q1.
    let last_3 = periods(birth, d("2008-02-28"))?;
    assert_eq!(last_3.age, 3);
    assert_eq!(last_3.year.start, "2007-03-01");
    assert_eq!(last_3.year.end, "2008-02-28");
    assert_eq!(last_3.current.number, 4);
    assert_eq!(last_3.upcoming[1].age, 4);
    assert_eq!(last_3.upcoming[1].start, "2008-02-29");

    let first_4 = periods(birth, d("2008-02-29"))?;
    assert_eq!(first_4.age, 4);
    assert_eq!(first_4.year.start, "2008-02-29");
    assert_eq!(first_4.year.end, "2009-02-28");
    assert_eq!(first_4.current.number, 1);
    assert_contiguous_upcoming(birth, d("2008-02-29"))?;
    Ok(())
}

#[test]
fn debug_output_redacts_birth_date_and_period_dates() {
    let view = ProfileView {
        birth_date: Some("2000-03-15".to_string()),
        periods: compute_life_periods(d("2000-03-15"), d("2026-06-20")),
        name: Some("Alex Example".to_string()),
        phone: Some("0800000000".to_string()),
        email: Some("alex@example.test".to_string()),
        location: Some("Sample City".to_string()),
        purpose: Some("Build calm useful tools\nCare for health".to_string()),
        has_photo: false,
        photo_updated_at: None,
    };
    let dbg = format!("{view:?}");
    assert!(!dbg.contains("2000-03-15"));
    assert!(!dbg.contains("2026-03-15"));
    assert!(!dbg.contains("2026-06-15"));
    assert!(!dbg.contains("Alex Example"));
    assert!(!dbg.contains("0800000000"));
    assert!(!dbg.contains("alex@example.test"));
    assert!(!dbg.contains("Sample City"));
    assert!(!dbg.contains("Build calm useful tools"));
    assert!(dbg.contains("<redacted>"));
}
