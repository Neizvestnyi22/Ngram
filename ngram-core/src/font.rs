//! Looks into a font file before the system does: is it whole, how is it called and which letters it has.

#[derive(Debug, PartialEq, Default)]
pub struct Font {
    pub family: String,
    pub weight: u16,
    pub italic: bool,
    pub cyrillic: bool,
    pub latin: bool,
}

struct Data<'a>(&'a [u8]);

impl<'a> Data<'a> {
    fn u16(&self, at: usize) -> Option<u16> {
        self.0.get(at..at.checked_add(2)?).map(|b| u16::from_be_bytes([b[0], b[1]]))
    }

    fn u32(&self, at: usize) -> Option<u32> {
        self.0.get(at..at.checked_add(4)?).map(|b| u32::from_be_bytes([b[0], b[1], b[2], b[3]]))
    }

    fn part(&self, at: usize, len: usize) -> Option<Data<'a>> {
        self.0.get(at..at.checked_add(len)?).map(Data)
    }

    fn table(&self, name: &[u8; 4]) -> Option<Data<'a>> {
        let count = usize::from(self.u16(4)?);
        let record = (0..count).map(|i| 12 + i * 16).find(|&r| self.0.get(r..r + 4) == Some(name))?;
        self.part(self.u32(record + 8)? as usize, self.u32(record + 12)? as usize)
    }

    /// Glyph of a character, as formats 4 and 12 have it; a font without either of them is of no use here.
    fn has(&self, wanted: u32) -> bool {
        let count = usize::from(self.u16(2).unwrap_or(0));
        (0..count).any(|i| {
            let r = 4 + i * 8;
            let unicode = matches!((self.u16(r), self.u16(r + 2)), (Some(0), _) | (Some(3), Some(1 | 10)));
            unicode && self.u32(r + 4).and_then(|at| self.maps(at as usize, wanted)).unwrap_or(false)
        })
    }

    fn maps(&self, at: usize, wanted: u32) -> Option<bool> {
        match self.u16(at)? {
            4 => {
                let twice = usize::from(self.u16(at + 6)?);
                for i in (0..twice).step_by(2) {
                    let end = u32::from(self.u16(at + 14 + i)?);
                    if wanted > end {
                        continue;
                    }
                    if wanted < u32::from(self.u16(at + 16 + twice + i)?) {
                        return Some(false);
                    }
                    let delta = self.u16(at + 16 + 2 * twice + i)?;
                    let place = at + 16 + 3 * twice + i;
                    let offset = usize::from(self.u16(place)?);
                    if offset == 0 {
                        return Some((wanted as u16).wrapping_add(delta) != 0);
                    }
                    let start = u32::from(self.u16(at + 16 + twice + i)?);
                    return Some(self.u16(place + offset + 2 * (wanted - start) as usize)? != 0);
                }
                Some(false)
            }
            12 => {
                let groups = self.u32(at + 12)? as usize;
                for i in 0..groups.min(100_000) {
                    let group = at + 16 + i * 12;
                    if wanted <= self.u32(group + 4)? {
                        return Some(wanted >= self.u32(group)?);
                    }
                }
                Some(false)
            }
            _ => None,
        }
    }

    /// The family for people (16), or the family of four styles (1).
    fn name(&self) -> Option<String> {
        let (count, texts) = (usize::from(self.u16(2)?), usize::from(self.u16(4)?));
        let mut best: Option<(u16, String)> = None;
        for r in (0..count).map(|i| 6 + i * 12) {
            let (platform, language, id) = (self.u16(r)?, self.u16(r + 4)?, self.u16(r + 6)?);
            if id != 1 && id != 16 || platform == 3 && language != 0x409 {
                continue;
            }
            let Some(raw) = self.part(texts + usize::from(self.u16(r + 10)?), usize::from(self.u16(r + 8)?)) else { continue };
            let text = if platform == 1 {
                raw.0.iter().map(|&b| if b.is_ascii() { b as char } else { ' ' }).collect()
            } else {
                String::from_utf16_lossy(&raw.0.chunks_exact(2).map(|b| u16::from_be_bytes([b[0], b[1]])).collect::<Vec<_>>())
            };
            let text: String = text.chars().filter(|c| !c.is_control() && *c != '|').take(60).collect();
            if !text.trim().is_empty() && best.as_ref().is_none_or(|b| id > b.0) {
                best = Some((id, text.trim().to_string()));
            }
        }
        best.map(|b| b.1)
    }
}

/// None: this is not a whole TrueType or OpenType font.
pub fn look(bytes: &[u8]) -> Option<Font> {
    let data = Data(bytes);
    if !matches!(bytes.get(..4)?, b"\0\x01\0\0" | b"OTTO" | b"true") {
        return None;
    }
    let count = usize::from(data.u16(4)?);
    for r in (0..count).map(|i| 12 + i * 16) {
        data.part(data.u32(r + 8)? as usize, data.u32(r + 12)? as usize)?;
    }
    for needed in [b"head", b"hhea", b"hmtx", b"maxp"] {
        data.table(needed)?;
    }
    if data.table(b"glyf").is_none() && data.table(b"CFF ").is_none() && data.table(b"CFF2").is_none() {
        return None;
    }
    let letters = data.table(b"cmap")?;
    let os2 = data.table(b"OS/2");
    Some(Font {
        family: data.table(b"name").and_then(|t| t.name()).unwrap_or_default(),
        weight: os2.as_ref().and_then(|t| t.u16(4)).unwrap_or(400),
        italic: data.table(b"head")?.u16(44).is_some_and(|style| style & 2 != 0),
        cyrillic: "жщыяЖ".chars().all(|c| letters.has(c as u32)),
        latin: "agQz".chars().all(|c| letters.has(c as u32)),
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    fn font(letters: &[(u16, u16)], name: &str) -> Vec<u8> {
        let mut cmap: Vec<u8> = [0u16, 1, 3, 1, 0, 12].iter().flat_map(|v| v.to_be_bytes()).collect();
        let segments: Vec<(u16, u16)> = letters.iter().copied().chain([(0xFFFF, 0xFFFF)]).collect();
        let mut table = vec![4u16, 0, 0, segments.len() as u16 * 2, 0, 0, 0];
        table.extend(segments.iter().map(|s| s.1));
        table.push(0);
        table.extend(segments.iter().map(|s| s.0));
        table.extend(segments.iter().map(|s| if s.0 == 0xFFFF { 1 } else { 5 }));
        table.extend(segments.iter().map(|_| 0));
        cmap.extend(table.iter().flat_map(|v| v.to_be_bytes()));
        let text: Vec<u8> = name.encode_utf16().flat_map(|v| v.to_be_bytes()).collect();
        let mut names: Vec<u8> = [0u16, 1, 18, 3, 1, 0x409, 1, text.len() as u16, 0].iter().flat_map(|v| v.to_be_bytes()).collect();
        names.extend(text);
        let mut head = vec![0u8; 54];
        head[45] = 2;
        let tables: Vec<(&[u8; 4], Vec<u8>)> =
            vec![(b"cmap", cmap), (b"glyf", vec![0; 4]), (b"head", head), (b"hhea", vec![0; 36]), (b"hmtx", vec![0; 4]), (b"maxp", vec![0; 6]), (b"name", names)];
        let mut out = vec![0, 1, 0, 0, 0, tables.len() as u8, 0, 0, 0, 0, 0, 0];
        let mut at = 12 + tables.len() * 16;
        for (tag, body) in &tables {
            out.extend_from_slice(*tag);
            out.extend(0u32.to_be_bytes());
            out.extend((at as u32).to_be_bytes());
            out.extend((body.len() as u32).to_be_bytes());
            at += body.len();
        }
        for (_, body) in tables {
            out.extend(body);
        }
        out
    }

    #[test]
    fn reads() {
        let both = look(&font(&[(0x20, 0x7E), (0x400, 0x45F)], "Моя Буква")).unwrap();
        assert_eq!(both, Font { family: "Моя Буква".into(), weight: 400, italic: true, cyrillic: true, latin: true });
        let latin = look(&font(&[(0x20, 0x7E)], "Plain")).unwrap();
        assert!(latin.latin && !latin.cyrillic);
    }

    #[test]
    fn broken() {
        let whole = font(&[(0x20, 0x7E)], "Plain");
        for cut in 0..whole.len() {
            assert_eq!(look(&whole[..cut]), None, "{cut}");
        }
        assert_eq!(look(b"wOF2 and more bytes than twelve"), None);
        assert_eq!(look(b"<!DOCTYPE html><html>"), None);
        // any byte may be wrong: an answer or None, never a panic
        for at in 0..whole.len() {
            for value in [0u8, 1, 0x7F, 0xFF] {
                let mut bad = whole.clone();
                bad[at] = value;
                look(&bad);
            }
        }
    }
}
