use exiflens_core::exif_engine::*;
use serde_json::{json, Value};

fn ifd(buf: &mut Vec<u8>, fields: &[(u16, u16, u32, u32)]) {
    buf.extend((fields.len() as u16).to_le_bytes());
    for &(tag, kind, count, value) in fields {
        buf.extend(tag.to_le_bytes());
        buf.extend(kind.to_le_bytes());
        buf.extend(count.to_le_bytes());
        buf.extend(value.to_le_bytes());
    }
    buf.extend([0; 4]);
}
fn tiff(slow: bool) -> Vec<u8> {
    let mut b = b"II*\0\x08\0\0\0".to_vec();
    // 6 IFD0 entries, 6 Exif entries and 4 GPS entries.
    ifd(
        &mut b,
        &[
            (0x10f, 2, 6, 218),
            (0x110, 2, 4, u32::from_le_bytes(*b"Z 8\0")),
            (0x112, 3, 1, 6),
            (0x132, 2, 20, 224),
            (0x8769, 4, 1, 86),
            (0x8825, 4, 1, 164),
        ],
    );
    ifd(
        &mut b,
        &[
            (0x829a, 5, 1, 264),
            (0x829d, 5, 1, 272),
            (0x8827, 3, 1, 100),
            (if slow { 0x9004 } else { 0x9003 }, 2, 20, 244),
            (0x920a, 5, 1, 280),
            (0xa405, 3, 1, 52),
        ],
    );
    ifd(
        &mut b,
        &[(1, 2, 2, 83), (2, 5, 3, 288), (3, 2, 2, 87), (4, 5, 3, 312)],
    );
    assert_eq!(b.len(), 218);
    b.extend(b"NIKON\x002025:01:02 03:04:05\x002026:12:30 16:00:00\0");
    for n in [
        if slow { 2u32 } else { 1 },
        if slow { 1 } else { 250 },
        28,
        10,
        35,
        1,
        39,
        1,
        54,
        1,
        1512,
        100,
        116,
        1,
        24,
        1,
        2664,
        100,
    ] {
        b.extend(n.to_le_bytes())
    }
    // Add a LensModel entry by relocating the Exif IFD beyond the rational data.
    let offset = b.len() as u32;
    b[66..70].copy_from_slice(&offset.to_le_bytes());
    let entries = b[88..160].to_vec();
    b.extend(7u16.to_le_bytes());
    b.extend(entries);
    b.extend(0xa434u16.to_le_bytes());
    b.extend(2u16.to_le_bytes());
    b.extend(8u32.to_le_bytes());
    b.extend((offset + 90).to_le_bytes());
    b.extend([0; 4]);
    b.extend(b"35mm DX\0");
    b
}
fn segment(out: &mut Vec<u8>, marker: u8, data: &[u8]) {
    out.extend([255, marker]);
    out.extend(((data.len() + 2) as u16).to_be_bytes());
    out.extend(data)
}
fn jpeg() -> Vec<u8> {
    let mut b = vec![];
    jpeg_encoder::Encoder::new(&mut b, 85)
        .encode(&[128; 64], 8, 8, jpeg_encoder::ColorType::Luma)
        .unwrap();
    b
}
fn sample() -> Vec<u8> {
    let mut b = vec![255, 216];
    segment(&mut b, 225, &[&b"Exif\0\0"[..], &tiff(false)].concat());
    segment(&mut b, 225, b"XMP");
    segment(&mut b, 237, b"IPTC");
    segment(&mut b, 254, b"comment");
    segment(&mut b, 226, b"MPF\0");
    segment(&mut b, 226, b"ICC_PROFILE\0\x01\x01test");
    b.extend(&jpeg()[2..]);
    b
}
fn parse(b: &[u8]) -> Value {
    serde_json::from_str(&parse_exif_bytes(b)).unwrap()
}
fn stats(v: Value) -> Value {
    serde_json::from_str(&aggregate_stats(&v.to_string())).unwrap()
}
fn scan(b: &[u8]) -> &[u8] {
    &b[b.windows(2).position(|w| w == [255, 218]).unwrap()..]
}
#[test]
fn camera_and_coordinates() {
    let b = sample();
    let p = parse(&b);
    assert_eq!(p, parse(&b[..b.len() - scan(&b).len()]));
    assert_eq!(p["hasGps"], true);
    assert!((p["gpsLat"].as_f64().unwrap() + 39.9042).abs() < 1e-9);
    assert!((p["gpsLon"].as_f64().unwrap() + 116.4074).abs() < 1e-9);
    let expected = json!({"ok":true,"hasExif":true,"make":"NIKON","model":"Z 8","lens":"35mm DX","focalMm":35.0,"focal35Mm":52,"aperture":2.8,"iso":100,"shutterSec":0.004,"shutterLabel":"1/250","dateTime":"2026:12:30 16:00:00","orientation":6});
    for (k, v) in expected.as_object().unwrap() {
        assert_eq!(&p[k], v, "{k}")
    }
    let slow = parse(&tiff(true));
    assert_eq!(slow["shutterLabel"], "2.0s");
    assert_eq!(slow["dateTime"], "2025:01:02 03:04:05");
}
#[test]
fn invalid_gps_and_fraction() {
    let mut b = tiff(false);
    b[268..272].fill(0);
    b[300..304].fill(0);
    let p = parse(&b);
    assert_eq!(p["hasGps"], false);
    assert!(p["shutterSec"].is_null());
}
#[test]
fn lossless_strip() {
    let b = sample();
    for keep in [true, false] {
        let clean = strip_jpeg_metadata(&b, keep);
        let mut expected = vec![255, 216];
        if keep {
            segment(&mut expected, 226, b"ICC_PROFILE\0\x01\x01test")
        }
        expected.extend(&jpeg()[2..]);
        assert_eq!(clean, expected);
        assert_eq!(scan(&clean), scan(&b));
        let decode = |bytes: &[u8]| jpeg_decoder::Decoder::new(bytes).decode().unwrap();
        assert_eq!(decode(&clean), decode(&b));
        let p = parse(&clean);
        assert_eq!(p["ok"], true);
        assert_eq!(p["hasExif"], false);
        assert_eq!(p["hasGps"], false);
    }
}
#[test]
fn opaque_scan_and_fill() {
    let mut b = jpeg();
    b.splice(2..2, [255, 255, 254, 0, 3, 65, 255, 1]);
    let end = b.len() - 2;
    b.splice(
        end..end,
        [255, 0, 225, 255, 208, 255, 218, 0, 8, 1, 1, 0, 0, 63, 0],
    );
    let out = strip_jpeg_metadata(&b, false);
    assert_eq!(scan(&out), scan(&b));
    assert_eq!(&out[..4], &[255, 216, 255, 1]);
}
#[test]
fn bucket_edges_and_ranking() {
    let mut rows = vec![];
    for (i, f) in [23, 24, 35, 50, 85, 200, 201].into_iter().enumerate() {
        let name = ["A", "B", "C", "D", "E", "F", "F"][i];
        rows.push(json!({"camera":name,"lens":name,"focal":f,"aperture":([1.8,2.,2.8,3.2,5.6,6.3,8.][i]),"hasGps":i==1}));
    }
    rows.push(json!({"hasExif":false,"focal":35}));
    rows.push(json!({}));
    let s = stats(json!(rows));
    assert_eq!(s["total"], 9);
    assert_eq!(s["withExif"], 7);
    assert_eq!(s["withGps"], 1);
    for (k, counts) in [
        ("focalBuckets", vec![1, 1, 1, 1, 2, 1]),
        ("apertureBuckets", vec![1, 2, 2, 2]),
    ] {
        for (i, c) in counts.iter().enumerate() {
            assert_eq!(s[k][i]["count"], *c)
        }
    }
    assert_eq!(s["topCameras"], s["topLenses"]);
    assert_eq!(s["topCameras"].as_array().unwrap().len(), 5);
    assert_eq!(s["topCameras"][0], json!({"name":"F","count":2}));
    assert_eq!(s["topCameras"][1]["name"], "A");
    let s = stats(json!([parse(&sample()), parse(&jpeg())]));
    assert_eq!(s["withExif"], 1);
    assert_eq!(s["focalBuckets"][3]["count"], 1);
}
#[test]
fn malformed_inputs() {
    for s in ["", "null", "{}", "[true]", "[{}", "[]junk"] {
        assert_eq!(aggregate_stats(s), aggregate_stats("[]"))
    }
    let b = sample();
    for i in 0..b.len() {
        assert!(strip_jpeg_metadata(&b[..i], true).is_empty());
        parse(&b[..i]);
    }
    for bad in [
        &b"abc"[..],
        b"\xff\xd8\xff\xe1\0\x01",
        b"\xff\xd8\xff\xda\0\x02\xff\xd9",
    ] {
        assert!(strip_jpeg_metadata(bad, false).is_empty());
        assert_eq!(parse(bad)["hasExif"], false)
    }
}

#[test]
fn nikon_nef_style_tiff_without_jpeg() {
    let mut raw = tiff(false);
    assert!(raw.starts_with(b"II*\0"));
    let make = raw.len() as u32;
    raw.extend(b"NIKON CORPORATION\0");
    let model = raw.len() as u32;
    raw.extend(b"NIKON Z 8\0");
    raw[14..18].copy_from_slice(&18u32.to_le_bytes());
    raw[18..22].copy_from_slice(&make.to_le_bytes());
    raw[26..30].copy_from_slice(&10u32.to_le_bytes());
    raw[30..34].copy_from_slice(&model.to_le_bytes());
    let native = exif::Reader::new()
        .read_from_container(&mut std::io::Cursor::new(&raw))
        .unwrap();
    assert!(native
        .get_field(exif::Tag::FocalLength, exif::In::PRIMARY)
        .is_some());
    let p = parse(&raw);
    let mut expected = parse(&sample());
    expected["make"] = json!("NIKON CORPORATION");
    expected["model"] = json!("NIKON Z 8");
    assert_eq!(p, expected);
    assert_eq!(p["focalMm"], 35.0);
    assert_eq!(p["aperture"], 2.8);
    assert_eq!(p["iso"], 100);
}

#[test]
fn dng_subifds_and_thumbnail_fallback() {
    let mut raw = tiff(false);
    let expected = parse(&raw);
    // Reuse the complete Nikon directory at offset 8 as a child of a new IFD0.
    let table = raw.len() as u32;
    raw.extend(u32::MAX.to_le_bytes());
    raw.extend(8u32.to_le_bytes());
    let root = raw.len() as u32;
    raw[4..8].copy_from_slice(&root.to_le_bytes());
    ifd(&mut raw, &[(330, 4, 2, table), (0xc612, 1, 4, 0x0401)]);
    assert_eq!(parse(&raw), expected);
    // Inline IFD pointer forming a cycle. The next IFD must still be usable.
    let pos = root as usize;
    raw[pos + 4..pos + 6].copy_from_slice(&13u16.to_le_bytes());
    raw[pos + 6..pos + 10].copy_from_slice(&1u32.to_le_bytes());
    raw[pos + 10..pos + 14].copy_from_slice(&root.to_le_bytes());
    raw[pos + 26..pos + 30].copy_from_slice(&8u32.to_le_bytes());
    assert_eq!(parse(&raw), expected);
    // Main directory wins over the thumbnail, even for a direct exposure tag.
    raw[pos + 14..pos + 26].copy_from_slice(&[0x27, 0x88, 3, 0, 1, 0, 0, 0, 200, 0, 0, 0]);
    assert_eq!(parse(&raw)["iso"], 200);
    for end in 0..raw.len() {
        parse(&raw[..end]);
    }
}

#[test]
fn big_endian_tiff_subifd() {
    let raw = b"MM\0*\0\0\0\x08\0\x01\x01\x4a\0\x04\0\0\0\x01\0\0\0\x1a\0\0\0\0\
                \0\x01\x88\x27\0\x03\0\0\0\x01\x01\x90\0\0\0\0\0\0";
    assert_eq!(parse(raw)["iso"], 400);
}
