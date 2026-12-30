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

// kamadak-exif follows Exif/GPS pointers and up to eight linked TIFF IFDs,
// but not the SubIFDs tag (330). Link those directories in the owned copy,
// preserving file-relative value offsets and leaving the caller's bytes intact.
fn raw_directories(data: &[u8]) -> Vec<u8> {
    let le = data.starts_with(b"II");
    let short = |p: &[u8]| {
        let b = [p[0], p[1]];
        if le {
            u16::from_le_bytes(b)
        } else {
            u16::from_be_bytes(b)
        }
    };
    let long = |p: &[u8]| {
        let b = [p[0], p[1], p[2], p[3]];
        if le {
            u32::from_le_bytes(b)
        } else {
            u32::from_be_bytes(b)
        }
    };
    let mut buf = data.to_vec();
    let mut pending = vec![long(&data[4..])];
    let mut dirs = Vec::new();
    while let Some(offset) = pending.pop() {
        let start = offset as usize;
        if start < 8
            || start > data.len().saturating_sub(6)
            || dirs.iter().any(|&(p, _)| p == offset)
        {
            continue;
        }
        let end = start + 2 + 12 * short(&data[start..]) as usize;
        let Some(next) = data.get(end..end + 4) else {
            continue;
        };
        dirs.push((offset, end));
        if dirs.len() == 8 {
            break;
        }
        pending.push(long(next));
        for entry in data[start + 2..end].as_chunks::<12>().0 {
            if short(entry) != 330 || !matches!(short(&entry[2..]), 4 | 13) {
                continue;
            }
            let count = long(&entry[4..]).min(8) as usize;
            let offsets = if count == 1 {
                &entry[8..]
            } else {
                let base = long(&entry[8..]) as usize;
                let Some(bytes) = data.get(base..) else { break };
                bytes
            };
            for ptr in offsets.as_chunks::<4>().0.iter().take(count).rev() {
                pending.push(long(ptr));
            }
            break;
        }
    }
    for (i, &(_, end)) in dirs.iter().enumerate() {
        let next = dirs.get(i + 1).map_or(0, |d| d.0);
        let bytes = if le {
            next.to_le_bytes()
        } else {
            next.to_be_bytes()
        };
        buf[end..end + 4].copy_from_slice(&bytes);
    }
    buf
}

#[derive(Clone, Copy)]
struct Directory<'a>(&'a Exif, In);
fn field(e: Directory<'_>, t: Tag) -> Option<&Value> {
    let f = e.0.get_field(t, e.1).or_else(|| {
        // Some RAW writers store exposure tags directly in the image IFD.
        if t.0 == exif::Context::Exif {
            e.0.get_field(Tag(exif::Context::Tiff, t.1), e.1)
        } else {
            None
        }
    })?;
    Some(&f.value)
}
fn ascii(e: Directory<'_>, t: Tag) -> String {
    if let Some(Value::Ascii(v)) = field(e, t) {
        if let Some(s) = v.first() {
            return String::from_utf8_lossy(s).trim().to_owned();
        }
    }
    String::new()
}
fn rational(e: Directory<'_>, t: Tag, i: usize) -> Option<f64> {
    let Value::Rational(v) = field(e, t)? else {
        return None;
    };
    let r = v.get(i)?;
    (r.denom != 0).then(|| r.to_f64())
}
fn coordinate(
    e: Directory<'_>,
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
    let result = if data.len() >= 8 && (data.starts_with(b"II*\0") || data.starts_with(b"MM\0*")) {
        Reader::new()
            .continue_on_error(true)
            .read_raw(raw_directories(data))
            .or_else(|err| err.distill_partial_result(|_| {}))
    } else {
        Reader::new().read_from_container(&mut Cursor::new(data))
    };
    let e = match result {
        Ok(e) => e,
        Err(err) => {
            return Photo {
                ok: matches!(err, exif::Error::NotFound(_)),
                ..Photo::default()
            }
        }
    };
    let dirs = || (0..8).map(|i| Directory(&e, In(i)));
    let uint = |t| dirs().find_map(|d| field(d, t)?.get_uint(0).filter(|v| *v > 0));
    let number = |t| dirs().find_map(|d| rational(d, t, 0).filter(|v| *v > 0.));
    let text = |t| {
        dirs()
            .map(|d| ascii(d, t))
            .find(|s| !s.is_empty())
            .unwrap_or_default()
    };
    let shutter_sec = number(Tag::ExposureTime);
    let shutter_label = match shutter_sec {
        Some(x) if x <= 0.5 => format!("1/{:.0}", 1. / x),
        Some(x) => format!("{x:.1}s"),
        None => String::new(),
    };
    let mut date_time = text(Tag::DateTimeOriginal);
    if date_time.is_empty() {
        date_time = text(Tag::DateTime)
    }
    // Never combine coordinates from unrelated images.
    let coordinates = |d| {
        (
            coordinate(d, Tag::GPSLatitude, Tag::GPSLatitudeRef, "N", "S", 90.),
            coordinate(d, Tag::GPSLongitude, Tag::GPSLongitudeRef, "E", "W", 180.),
        )
    };
    let primary = coordinates(Directory(&e, In::PRIMARY));
    let (gps_lat, gps_lon) = std::iter::once(primary)
        .chain(dirs().skip(1).map(coordinates))
        .find(|(lat, lon)| lat.is_some() && lon.is_some())
        .unwrap_or(primary);
    let has_exif = e.fields().next().is_some();
    Photo {
        ok: true,
        has_exif,
        make: text(Tag::Make),
        model: text(Tag::Model),
        lens: text(Tag::LensModel),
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
