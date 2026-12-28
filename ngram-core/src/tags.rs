//! Writes a title, a performer, words and a picture into mp3 and m4a files without touching the sound.

pub struct Tags<'a> {
    pub title: &'a str,
    pub performer: &'a str,
    pub words: &'a str,
    /// A JPEG or PNG picture; empty: none.
    pub cover: &'a [u8],
}

pub fn write(file: &[u8], tags: &Tags) -> Option<Vec<u8>> {
    if file.get(4..8) == Some(b"ftyp") {
        mp4(file, tags)
    } else if file.starts_with(b"ID3") || matches!(file, [0xFF, b, ..] if b & 0xE0 == 0xE0) {
        Some(mp3(file, tags))
    } else {
        None
    }
}

fn png(cover: &[u8]) -> bool {
    cover.starts_with(&[0x89, b'P', b'N', b'G'])
}

// ---- mp3: ID3v2.3 in front of the sound ----

fn mp3(file: &[u8], tags: &Tags) -> Vec<u8> {
    let mut sound = file;
    // several tags in a row happen
    while let Some(h) = sound.get(..10).filter(|h| h.starts_with(b"ID3")) {
        let size = h[6..10].iter().fold(0usize, |n, &b| n << 7 | (b & 0x7F) as usize);
        let whole = 10 + size + if h[5] & 0x10 != 0 { 10 } else { 0 };
        sound = sound.get(whole..).unwrap_or(&[]);
    }
    if sound.len() >= 128 && sound[sound.len() - 128..].starts_with(b"TAG") {
        sound = &sound[..sound.len() - 128];
    }
    let wide = |s: &str| -> Vec<u8> { [0xFF, 0xFE].into_iter().chain(s.encode_utf16().flat_map(u16::to_le_bytes)).collect() };
    let mut frames = Vec::new();
    let mut frame = |id: &[u8; 4], body: Vec<u8>| {
        frames.extend_from_slice(id);
        frames.extend((body.len() as u32).to_be_bytes());
        frames.extend([0, 0]);
        frames.extend(body);
    };
    for (id, text) in [(b"TIT2", tags.title), (b"TPE1", tags.performer)] {
        if !text.is_empty() {
            frame(id, [vec![1], wide(text)].concat());
        }
    }
    if !tags.words.is_empty() {
        frame(b"USLT", [b"\x01und".to_vec(), wide(""), vec![0, 0], wide(tags.words)].concat());
    }
    if !tags.cover.is_empty() {
        let mime: &[u8] = if png(tags.cover) { b"\0image/png\0\x03\0" } else { b"\0image/jpeg\0\x03\0" };
        frame(b"APIC", [mime, tags.cover].concat());
    }
    let size = frames.len();
    let mut out = Vec::with_capacity(size + sound.len() + 10);
    out.extend_from_slice(b"ID3\x03\0\0");
    out.extend([21, 14, 7, 0].map(|shift| (size >> shift & 0x7F) as u8));
    out.extend(frames);
    out.extend_from_slice(sound);
    out
}

// ---- m4a: the "udta" box inside "moov" ----

fn boxed(name: &[u8; 4], body: &[u8]) -> Vec<u8> {
    let mut out = ((body.len() + 8) as u32).to_be_bytes().to_vec();
    out.extend_from_slice(name);
    out.extend_from_slice(body);
    out
}

/// Name, start and end of every box in `from..to`, the header included.
fn boxes(file: &[u8], from: usize, to: usize) -> Option<Vec<([u8; 4], usize, usize)>> {
    let mut out = Vec::new();
    let mut at = from;
    while at + 8 <= to {
        let size = u32::from_be_bytes(file.get(at..at + 4)?.try_into().ok()?) as usize;
        let size = match size {
            0 => to - at,
            1 => usize::try_from(u64::from_be_bytes(file.get(at + 8..at + 16)?.try_into().ok()?)).ok()?,
            n => n,
        };
        let end = at.checked_add(size).filter(|&e| size >= 8 && e <= to)?;
        out.push((file[at + 4..at + 8].try_into().ok()?, at, end));
        at = end;
    }
    Some(out)
}

fn mp4(file: &[u8], tags: &Tags) -> Option<Vec<u8>> {
    let top = boxes(file, 0, file.len())?;
    let &(_, start, end) = top.iter().find(|b| &b.0 == b"moov")?;
    let mut moov = Vec::new();
    for (name, a, b) in boxes(file, start + 8, end)? {
        if &name != b"udta" {
            moov.extend_from_slice(&file[a..b]);
        }
    }
    let data = |kind: u32, body: &[u8]| boxed(b"data", &[&kind.to_be_bytes()[..], &[0; 4], body].concat());
    let mut list = Vec::new();
    for (name, text) in [(b"\xA9nam", tags.title), (b"\xA9ART", tags.performer), (b"\xA9lyr", tags.words)] {
        if !text.is_empty() {
            list.extend(boxed(name, &data(1, text.as_bytes())));
        }
    }
    if !tags.cover.is_empty() {
        list.extend(boxed(b"covr", &data(if png(tags.cover) { 14 } else { 13 }, tags.cover)));
    }
    let hdlr = boxed(b"hdlr", b"\0\0\0\0\0\0\0\0mdirappl\0\0\0\0\0\0\0\0\0");
    let meta = boxed(b"meta", &[&[0; 4][..], &hdlr, &boxed(b"ilst", &list)].concat());
    moov.extend(boxed(b"udta", &meta));
    let mut moov = boxed(b"moov", &moov);

    // what stood behind has moved, and the table of places must know
    let shift = moov.len() as i64 - (end - start) as i64;
    if shift != 0 {
        let size = moov.len();
        places(&mut moov, 8, size, end as u64, shift)?;
    }
    Some([&file[..start], &moov, &file[end..]].concat())
}

fn places(moov: &mut [u8], from: usize, to: usize, behind: u64, shift: i64) -> Option<()> {
    for (name, a, b) in boxes(moov, from, to)? {
        match &name {
            b"trak" | b"mdia" | b"minf" | b"stbl" => places(moov, a + 8, b, behind, shift)?,
            b"stco" | b"co64" => {
                let wide = if &name == b"stco" { 4 } else { 8 };
                let count = u32::from_be_bytes(moov.get(a + 12..a + 16)?.try_into().ok()?) as usize;
                if a + 16 + count.checked_mul(wide)? > b {
                    return None;
                }
                for i in 0..count {
                    let place = &mut moov[a + 16 + i * wide..a + 16 + (i + 1) * wide];
                    let old = place.iter().fold(0u64, |n, &x| n << 8 | x as u64);
                    if old >= behind {
                        let new = old.checked_add_signed(shift)?;
                        if wide == 4 && new > u32::MAX as u64 {
                            return None;
                        }
                        place.copy_from_slice(&new.to_be_bytes()[8 - wide..]);
                    }
                }
            }
            _ => {}
        }
    }
    Some(())
}

#[cfg(test)]
mod tests {
    use super::*;

    const TAGS: Tags = Tags { title: "Песня", performer: "Ngram", words: "ля\nля", cover: &[0xFF, 0xD8, 1, 2, 3] };

    fn m4a(front: bool) -> Vec<u8> {
        let ftyp = boxed(b"ftyp", b"M4A \0\0\0\0");
        let mdat = boxed(b"mdat", b"SOUND123");
        let make = |place: u32| {
            let stco = boxed(b"stco", &[&[0; 4][..], &1u32.to_be_bytes(), &place.to_be_bytes()].concat());
            let deep = [b"stbl", b"minf", b"mdia", b"trak"].iter().fold(stco, |inner, name| boxed(name, &inner));
            boxed(b"moov", &[boxed(b"mvhd", &[7; 20]), deep, boxed(b"udta", b"old tags")].concat())
        };
        let size = make(0).len();
        if front {
            [ftyp.clone(), make((ftyp.len() + size + 8) as u32), mdat].concat()
        } else {
            [ftyp.clone(), mdat, make(ftyp.len() as u32 + 8)].concat()
        }
    }

    fn place(file: &[u8]) -> usize {
        let at = file.windows(4).position(|w| w == b"stco").unwrap();
        u32::from_be_bytes(file[at + 12..at + 16].try_into().unwrap()) as usize
    }

    #[test]
    fn m4a_sound_is_still_found() {
        for front in [true, false] {
            let file = m4a(front);
            assert_eq!(&file[place(&file)..][..8], b"SOUND123");
            let once = write(&file, &TAGS).unwrap();
            let twice = write(&once, &TAGS).unwrap();
            assert_eq!(once, twice);
            assert_eq!(&once[place(&once)..][..8], b"SOUND123");
            assert!(once.windows(10).any(|w| w == "Песня".as_bytes()));
            assert!(!once.windows(8).any(|w| w == b"old tags"));
            assert_eq!(boxes(&once, 0, once.len()).unwrap().len(), 3);
        }
    }

    #[test]
    fn mp3_replaces_tags() {
        let sound = [&[0xFF, 0xFB, 0x90, 0][..], &[5; 300]].concat();
        let once = write(&sound, &TAGS).unwrap();
        let old = [once.clone(), b"TAG".to_vec(), vec![1; 125]].concat();
        assert_eq!(write(&old, &TAGS).unwrap(), once);
        assert!(once.ends_with(&sound));
        assert!(once.windows(4).any(|w| w == b"APIC"));
    }

    #[test]
    fn broken_files_do_no_harm() {
        assert!(write(b"OggS....", &TAGS).is_none());
        let mut file = m4a(true);
        file.truncate(60);
        assert!(write(&file, &TAGS).is_none());
        assert!(write(b"ID3\x03\0\0\x7F\x7F\x7F\x7F", &TAGS).unwrap().starts_with(b"ID3"));
        assert!(write(&[], &TAGS).is_none());
    }
}
