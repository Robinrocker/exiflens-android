use exif::{Exif, In, Reader, Tag, Value};
use serde::Serialize;
use serde_json::{json, Value as Json};
use std::{collections::BTreeMap, io::Cursor, panic::catch_unwind};

#[derive(Default, Serialize)]
#[serde(rename_all = "camelCase")]
struct Photo {
    ok: bool,
    has_exif: bool,
    make: String,
    model: String,
    lens: String,
    focal_mm: Option<f64>,
    #[serde(rename = "focal35Mm")]
    focal35_mm: Option<u32>,
    aperture: Option<f64>,
    shutter_sec: Option<f64>,
    shutter_label: String,
    iso: Option<u32>,
    date_time: String,
    has_gps: bool,
    gps_lat: Option<f64>,
    gps_lon: Option<f64>,
    orientation: Option<u32>,
}

fn field(e: &Exif, t: Tag) -> Option<&Value> {
    Some(&e.get_field(t, In::PRIMARY)?.value)
}
fn ascii(e: &Exif, t: Tag) -> String {
    if let Some(Value::Ascii(v)) = field(e, t) {
        if let Some(s) = v.first() {
            return String::from_utf8_lossy(s).trim().to_owned();
        }
    }
    String::new()
}
fn rational(e: &Exif, t: Tag, i: usize) -> Option<f64> {
    let Value::Rational(v) = field(e, t)? else {
        return None;
    };
    let r = v.get(i)?;
    (r.denom != 0).then(|| r.to_f64())
}
fn coordinate(
    e: &Exif,
    t: Tag,
    reference: Tag,
    positive: &str,
    negative: &str,
    max: f64,
) -> Option<f64> {
    let d = rational(e, t, 0)?;
    let m = rational(e, t, 1)?;
    let s = rational(e, t, 2)?;
    let x = d + m / 60. + s / 3600.;
    if m >= 60. || s >= 60. || x > max {
        return None;
    }
    let dir = ascii(e, reference);
    if dir == positive {
        Some(x)
    } else if dir == negative {
        Some(-x)
    } else {
        None
    }
}
fn read_photo(data: &[u8]) -> Photo {
    let e = match Reader::new().read_from_container(&mut Cursor::new(data)) {
        Ok(e) => e,
        Err(err) => {
            return Photo {
                ok: matches!(err, exif::Error::NotFound(_)),
                ..Photo::default()
            }
        }
    };
    let uint = |t| field(&e, t)?.get_uint(0).filter(|v| *v > 0);
    let number = |t| rational(&e, t, 0).filter(|v| *v > 0.);
    let shutter_sec = number(Tag::ExposureTime);
    let shutter_label = match shutter_sec {
        Some(x) if x <= 0.5 => format!("1/{:.0}", 1. / x),
        Some(x) => format!("{x:.1}s"),
        None => String::new(),
    };
    let mut date_time = ascii(&e, Tag::DateTimeOriginal);
    if date_time.is_empty() {
        date_time = ascii(&e, Tag::DateTime)
    }
    let gps_lat = coordinate(&e, Tag::GPSLatitude, Tag::GPSLatitudeRef, "N", "S", 90.);
    let gps_lon = coordinate(&e, Tag::GPSLongitude, Tag::GPSLongitudeRef, "E", "W", 180.);
    let has_exif = e.fields().next().is_some();
    Photo {
        ok: true,
        has_exif,
        make: ascii(&e, Tag::Make),
        model: ascii(&e, Tag::Model),
        lens: ascii(&e, Tag::LensModel),
        focal_mm: number(Tag::FocalLength),
        focal35_mm: uint(Tag::FocalLengthIn35mmFilm),
        aperture: number(Tag::FNumber),
        shutter_sec,
        shutter_label,
        iso: uint(Tag::PhotographicSensitivity),
        date_time,
        has_gps: gps_lat.is_some() && gps_lon.is_some(),
        gps_lat,
        gps_lon,
        orientation: uint(Tag::Orientation).filter(|x| *x <= 8),
    }
}
pub fn parse_exif_bytes(data: &[u8]) -> String {
    serde_json::to_string(&catch_unwind(|| read_photo(data)).unwrap_or_default())
        .unwrap_or_else(|_| "{}".into())
}

pub fn strip_jpeg_metadata(data: &[u8], keep_icc: bool) -> Vec<u8> {
    strip(data, keep_icc).unwrap_or_default()
}
fn strip(data: &[u8], keep_icc: bool) -> Option<Vec<u8>> {
    if !data.starts_with(&[255, 216]) {
        return None;
    }
    let mut out = Vec::with_capacity(data.len());
    out.extend_from_slice(&data[..2]);
    let mut i = 2;
    loop {
        let start = i;
        if *data.get(i)? != 255 {
            return None;
        }
        while *data.get(i)? == 255 {
            i += 1;
        }
        let marker = data[i];
        i += 1;
        match marker {
            0x00 | 0xd0..=0xd9 => return None,
            0x01 => {
                out.extend_from_slice(&data[start..i]);
                continue;
            }
            _ => {}
        }
        let len = u16::from_be_bytes([*data.get(i)?, *data.get(i + 1)?]) as usize;
        let end = i.checked_add(len)?;
        let payload = data.get(i + 2..end)?;
        if marker == 0xda {
            // No marker interpretation inside entropy data. Accept trailing bytes after EOI.
            let components = *payload.first()? as usize;
            if !(1..=4).contains(&components)
                || len != 6 + 2 * components
                || !data[end..].windows(2).any(|w| w == [255, 217])
            {
                return None;
            }
            out.extend_from_slice(&data[start..]);
            return Some(out);
        }
        let keep = match marker {
            0xe1 | 0xed | 0xfe => false,
            0xe2 => keep_icc && payload.starts_with(b"ICC_PROFILE\0"),
            _ => true,
        };
        if keep {
            out.extend_from_slice(&data[start..end])
        }
        i = end;
    }
}

fn top(map: BTreeMap<&str, usize>) -> Vec<Json> {
    let mut pairs: Vec<_> = map.into_iter().collect();
    pairs.sort_by_key(|&(name, count)| (std::cmp::Reverse(count), name));
    pairs
        .into_iter()
        .take(5)
        .map(|(name, count)| json!({"name":name,"count":count}))
        .collect()
}
fn buckets<const N: usize>(labels: [&str; N], counts: [usize; N]) -> Vec<Json> {
    labels
        .into_iter()
        .zip(counts)
        .map(|(label, count)| json!({"label":label,"count":count}))
        .collect()
}
pub fn aggregate_stats(records_json: &str) -> String {
    let records = serde_json::from_str::<Vec<serde_json::Map<String, Json>>>(records_json)
        .unwrap_or_default();
    let (mut focal, mut aperture) = ([0usize; 6], [0usize; 4]);
    let (mut cameras, mut lenses) = (BTreeMap::new(), BTreeMap::new());
    let (mut with_exif, mut with_gps) = (0usize, 0usize);
    for row in &records {
        let number = |k: &str| row.get(k)?.as_f64().filter(|x| *x > 0.);
        let text = |k: &str| {
            row.get(k)
                .and_then(Json::as_str)
                .map(str::trim)
                .filter(|s| !s.is_empty())
        };
        let flag = |k: &str| row.get(k).and_then(Json::as_bool);
        if flag("hasExif") == Some(false) || flag("ok") == Some(false) {
            continue;
        }
        let camera = text("camera").or_else(|| text("model"));
        let lens = text("lens");
        let f = number("focal")
            .or_else(|| number("focal35Mm"))
            .or_else(|| number("focalMm"));
        let a = number("aperture");
        let gps = flag("hasGps") == Some(true);
        if flag("hasExif") == Some(true)
            || gps
            || camera.is_some()
            || lens.is_some()
            || f.is_some()
            || a.is_some()
            || number("iso").is_some()
            || text("make").is_some()
            || text("dateTime").is_some()
            || number("shutterSec").is_some()
            || number("orientation").is_some()
        {
            with_exif += 1
        }
        with_gps += usize::from(gps);
        if let Some(x) = f {
            let i = if x < 24. {
                0
            } else if x < 35. {
                1
            } else if x < 50. {
                2
            } else if x < 85. {
                3
            } else if x <= 200. {
                4
            } else {
                5
            };
            focal[i] += 1;
        }
        if let Some(x) = a {
            let i = if x <= 1.8 {
                0
            } else if x <= 2.8 {
                1
            } else if x <= 5.6 {
                2
            } else {
                3
            };
            aperture[i] += 1;
        }
        if let Some(name) = camera {
            *cameras.entry(name).or_default() += 1
        }
        if let Some(name) = lens {
            *lenses.entry(name).or_default() += 1
        }
    }
    json!({"total":records.len(),"withExif":with_exif,"withGps":with_gps,
 "focalBuckets":buckets(["<24mm","24-35","35-50","50-85","85-200",">200"],focal),
 "apertureBuckets":buckets(["<=f/1.8","f/2-2.8","f/3.2-5.6",">=f/6.3"],aperture),
 "topCameras":top(cameras),"topLenses":top(lenses)})
    .to_string()
}
