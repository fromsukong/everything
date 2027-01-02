use everything_domain::{
    Holding, PriceQuote, format_quantity, parse_price, parse_quantity, value_holdings, value_satang,
};
use std::collections::HashMap;

fn holding(id: &str, asset: &str, quantity: &str) -> Holding {
    Holding {
        id: id.to_string(),
        asset: asset.to_string(),
        quantity: quantity.to_string(),
        place: "SECRET_PLACE".to_string(),
        as_of: "2027-01-02".to_string(),
    }
}

#[test]
fn quantities_accept_18_integer_and_8_fraction_digits_only() {
    for ok in ["0", "1", "1.5", "0.00000001", "999999999999999999.99999999"] {
        assert!(parse_quantity(ok).is_some(), "{ok}");
    }
    for bad in [
        "",
        " 1",
        "-1",
        "+1",
        "1.",
        ".5",
        "1e5",
        "1,000",
        "1.2.3",
        "abc",
        "1.000000001",
        "1000000000000000000",
        "๑๒",
    ] {
        assert_eq!(parse_quantity(bad), None, "{bad}");
    }
}

#[test]
fn quantities_keep_one_canonical_spelling() {
    for (raw, canonical) in [
        ("001.50000000", "1.5"),
        ("0.0", "0"),
        ("100", "100"),
        ("0.00000001", "0.00000001"),
    ] {
        assert_eq!(
            parse_quantity(raw).map(format_quantity),
            Some(canonical.to_string())
        );
    }
}

#[test]
fn values_are_exact_satang_rounded_down() {
    let value = |quantity: &str, price: &str| {
        parse_quantity(quantity)
            .zip(parse_price(price))
            .and_then(|(q, p)| value_satang(q, p))
    };
    // 0.1 x 3 is not 0.30000000000000004 here.
    assert_eq!(value("0.1", "3"), Some(30));
    assert_eq!(value("0.00000001", "2000000"), Some(2));
    assert_eq!(value("0.00000001", "999999.99"), Some(0));
    assert_eq!(value("3", "0.333333333333"), Some(99));
    // Larger than a float keeps exactly.
    assert_eq!(
        value("12345678.12345678", "1000000"),
        Some(1_234_567_812_345_678)
    );
    // Price digits past the twelfth are dropped, not an error.
    assert_eq!(value("1000000000000", "0.0000000000019"), Some(100));
    // Too large for satang: no value instead of a wrong one.
    assert_eq!(value("999999999999999999", "999999999999999999"), None);
    assert_eq!(parse_price("0"), None);
    assert_eq!(parse_price("-1"), None);
}

#[test]
fn thb_is_worth_itself_and_unknown_assets_stay_unpriced() {
    let quotes = HashMap::from([(
        "BTC".to_string(),
        PriceQuote {
            price: parse_price("2000000").unwrap_or_default(),
            as_of: "2027-01-02T03:00:00Z".to_string(),
        },
    )]);
    let view = value_holdings(
        vec![
            holding("a", "THB", "1500.25"),
            holding("b", "BTC", "0.5"),
            holding("c", "XYZ", "7"),
        ],
        &quotes,
    );
    let values: Vec<_> = view.holdings.iter().map(|h| h.value_satang).collect();
    assert_eq!(values, [Some(150_025), Some(100_000_000), None]);
    assert_eq!(view.holdings[0].price_as_of, None);
    assert_eq!(
        view.holdings[1].price_as_of.as_deref(),
        Some("2027-01-02T03:00:00Z")
    );
    assert_eq!(view.total_satang, 100_150_025);
    assert_eq!(view.unpriced, 1);
}

#[test]
fn debug_output_hides_amounts_and_places() {
    let view = value_holdings(vec![holding("a", "THB", "987654")], &HashMap::new());
    let printed = format!("{view:?} {:?}", view.holdings);
    assert!(!printed.contains("SECRET_PLACE"));
    assert!(!printed.contains("987654"));
    assert!(!printed.contains("98765400"));
}
