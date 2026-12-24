//! Reads `__id__`, `__name__` and the rest from the source of a Python plugin, without Python.
//!
//! Does what `extera_utils/metadata_parser.py` does. `None` means "not sure": a syntax error or a value that is not made of
//! plain strings; the caller then asks the Python parser, which is slow but knows the whole language.

const MAX_SOURCE_BYTES: usize = 64 * 1024 * 1024;
const MAX_STATEMENT_CHARS: usize = 64 * 1024;
const KEYS: [&str; 11] = [
    "__id__", "__name__", "__description__", "__author__", "__version__", "__icon__", "__min_version__", "__requirements__", "__app_version__", "__sdk_version__", "__category__",
];

type Pairs = Vec<(String, String)>;

pub fn read(path: &str) -> Option<Pairs> {
    if std::fs::metadata(path).ok()?.len() > MAX_SOURCE_BYTES as u64 {
        return None;
    }
    parse(&String::from_utf8(std::fs::read(path).ok()?).ok()?)
}

pub fn parse(source: &str) -> Option<Pairs> {
    if source.starts_with('\u{feff}') || source.contains('\0') {
        return None;
    }
    if source.contains('\r') {
        return parse(&source.replace("\r\n", "\n").replace('\r', "\n"));
    }
    let mut found: Pairs = Vec::new();
    let mut put = |key: String, value: String| match found.iter_mut().find(|p| p.0 == key) {
        Some(old) => old.1 = value,
        None => found.push((key, value)),
    };
    for statement in statements(source)? {
        for (key, value) in (Value { text: statement, at: 0 }).statement()? {
            put(key, value);
        }
    }
    if let Some(i) = found.iter().position(|p| p.0 == "min_version") {
        let (_, least) = found.remove(i);
        if found.iter().all(|p| p.0 != "app_version") {
            found.push(("app_version".into(), format!(">={least}")));
        }
    }
    Some(found)
}

fn word(byte: u8) -> bool {
    byte.is_ascii_alphanumeric() || byte == b'_' || byte >= 0x80
}

/// The end of the string whose first quote is at `at`.
fn string_end(b: &[u8], at: usize) -> Option<usize> {
    let quote = b[at];
    let triple = b[at..].starts_with(&[quote; 3]);
    let mut i = at + if triple { 3 } else { 1 };
    loop {
        match *b.get(i)? {
            b'\\' => i += 2,
            c if c == quote && !triple => return Some(i + 1),
            _ if triple && b[i..].starts_with(&[quote; 3]) => return Some(i + 3),
            b'\n' if !triple => return None,
            _ => i += 1,
        }
    }
}

/// Top-level lines that begin with one of the keys, each with the line break that ends it. Cuts the text the way Python's `tokenize` does.
fn statements(source: &str) -> Option<Vec<&str>> {
    let b = source.as_bytes();
    let mut out = Vec::new();
    let mut indents = vec![0usize];
    let mut at = 0;
    'line: while at < b.len() {
        let mut column = 0;
        while let Some(c) = b.get(at) {
            column = match c {
                b' ' => column + 1,
                b'\t' => (column / 8 + 1) * 8,
                0x0c => 0,
                _ => break,
            };
            at += 1;
        }
        match b.get(at) {
            None => break,
            Some(b'#') => {
                at = b[at..].iter().position(|&c| c == b'\n').map_or(b.len(), |n| at + n + 1);
                continue;
            }
            Some(b'\n') => {
                at += 1;
                continue;
            }
            _ => {}
        }
        if column > *indents.last()? {
            indents.push(column);
        }
        while column < *indents.last()? {
            indents.pop();
            if column > *indents.last()? {
                return None;
            }
        }

        let (mut first, mut start, mut depth) = (true, None, 0u32);
        while at < b.len() {
            let c = b[at];
            match c {
                b' ' | b'\t' | 0x0c => {
                    at += 1;
                    continue;
                }
                b'#' => {
                    at = b[at..].iter().position(|&c| c == b'\n').map_or(b.len(), |n| at + n);
                    continue;
                }
                b'\n' => {
                    at += 1;
                    if depth > 0 {
                        continue;
                    }
                    if let Some(start) = start {
                        push(&mut out, &source[start..at]);
                    }
                    continue 'line;
                }
                b'\\' => {
                    if b.get(at + 1) != Some(&b'\n') {
                        return None;
                    }
                    at += 2;
                    if at >= b.len() {
                        return None;
                    }
                    continue;
                }
                b'"' | b'\'' => at = string_end(b, at)?,
                b'(' | b'[' | b'{' => {
                    depth += 1;
                    at += 1;
                }
                b')' | b']' | b'}' => {
                    depth = depth.checked_sub(1)?;
                    at += 1;
                }
                _ if word(c) => {
                    let end = b[at..].iter().position(|&c| !word(c)).map_or(b.len(), |n| at + n);
                    if first && indents.len() == 1 && KEYS.contains(&&source[at..end]) {
                        start = Some(at);
                    }
                    at = end;
                }
                _ => at += 1,
            }
            first = false;
        }
        if depth > 0 {
            return None;
        }
        if let Some(start) = start {
            push(&mut out, &source[start..]);
        }
    }
    Some(out)
}

fn push<'a>(out: &mut Vec<&'a str>, statement: &'a str) {
    if statement.len() <= MAX_STATEMENT_CHARS || statement.chars().count() <= MAX_STATEMENT_CHARS {
        out.push(statement);
    }
}

struct Value<'a> {
    text: &'a str,
    at: usize,
}

impl Value<'_> {
    fn peek(&self) -> Option<u8> {
        self.text.as_bytes().get(self.at).copied()
    }

    fn take(&mut self, byte: u8) -> bool {
        let yes = self.peek() == Some(byte);
        self.at += yes as usize;
        yes
    }

    fn space(&mut self, brackets: bool) {
        while let Some(c) = self.peek() {
            match c {
                b' ' | b'\t' | 0x0c => self.at += 1,
                b'\\' if self.text.as_bytes().get(self.at + 1) == Some(&b'\n') => self.at += 2,
                b'\n' if brackets => self.at += 1,
                b'#' if brackets => self.at = self.text[self.at..].find('\n').map_or(self.text.len(), |n| self.at + n),
                _ => return,
            }
        }
    }

    /// `__id__ = "a"; __name__ = "b"  # comment`
    fn statement(mut self) -> Option<Pairs> {
        let mut out = Vec::new();
        loop {
            self.space(false);
            let rest = &self.text[self.at..];
            if rest.is_empty() || rest.starts_with(['\n', '#']) {
                return (!out.is_empty()).then_some(out);
            }
            let name = &rest[..rest.bytes().position(|c| !word(c))?];
            if !KEYS.contains(&name) {
                return None;
            }
            self.at += name.len();
            self.space(false);
            if !self.take(b'=') || self.peek() == Some(b'=') {
                return None;
            }
            self.space(false);
            let value = if self.take(b'[') { self.list()? } else { self.string(false, 0)? };
            out.push((name[2..name.len() - 2].to_string(), value));
            self.space(false);
            if !self.take(b';') && !matches!(self.peek(), None | Some(b'\n' | b'#')) {
                return None;
            }
        }
    }

    /// `"a", "b"]` as `a,b`
    fn list(&mut self) -> Option<String> {
        let mut items = Vec::new();
        loop {
            self.space(true);
            if self.take(b']') {
                return Some(items.join(","));
            }
            items.push(self.string(true, 0)?);
            self.space(true);
            if !self.take(b',') && self.peek() != Some(b']') {
                return None;
            }
        }
    }

    /// `"a" 'b'` or the same in round brackets
    fn string(&mut self, brackets: bool, depth: u8) -> Option<String> {
        if self.take(b'(') {
            if depth > 4 {
                return None;
            }
            self.space(true);
            let value = self.string(true, depth + 1)?;
            self.space(true);
            return self.take(b')').then_some(value);
        }
        let mut out = String::new();
        let mut any = false;
        while let Some(c) = self.peek() {
            let raw = matches!(c, b'r' | b'R');
            if raw || matches!(c, b'u' | b'U') {
                self.at += 1;
            } else if !matches!(c, b'"' | b'\'') {
                break;
            }
            self.piece(raw, &mut out)?;
            any = true;
            self.space(brackets);
        }
        any.then_some(out)
    }

    fn piece(&mut self, raw: bool, out: &mut String) -> Option<()> {
        let b = self.text.as_bytes();
        if !matches!(self.peek()?, b'"' | b'\'') {
            return None;
        }
        let end = string_end(b, self.at)?;
        let quotes = if end - self.at >= 6 && b[self.at..].starts_with(&[b[self.at]; 3]) { 3 } else { 1 };
        let mut rest = &self.text[self.at + quotes..end - quotes];
        self.at = end;
        if raw {
            out.push_str(rest);
            return Some(());
        }
        while let Some(slash) = rest.find('\\') {
            out.push_str(&rest[..slash]);
            rest = &rest[slash + 1..];
            let c = rest.chars().next()?;
            rest = &rest[c.len_utf8()..];
            let mut number = |digits: usize| {
                let code = rest.get(..digits).filter(|d| d.bytes().all(|c| c.is_ascii_hexdigit()))?;
                rest = &rest[digits..];
                char::from_u32(u32::from_str_radix(code, 16).ok()?).filter(|&c| c != '\0')
            };
            match c {
                '\n' => {}
                '\\' | '\'' | '"' => out.push(c),
                'n' => out.push('\n'),
                't' => out.push('\t'),
                'r' => out.push('\r'),
                'a' => out.push('\x07'),
                'b' => out.push('\x08'),
                'f' => out.push('\x0c'),
                'v' => out.push('\x0b'),
                'x' => out.push(number(2)?),
                'u' => out.push(number(4)?),
                'U' => out.push(number(8)?),
                'N' | '0'..='7' => return None,
                _ => {
                    out.push('\\');
                    out.push(c);
                }
            }
        }
        out.push_str(rest);
        Some(())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn get(source: &str) -> Option<Vec<String>> {
        parse(source).map(|p| p.iter().map(|(k, v)| format!("{k}={v}")).collect())
    }

    #[test]
    fn a_usual_plugin() {
        let source = "\"\"\"Docs\n__id__ = 'no'\n\"\"\"\ntry:\n    import missing\nexcept Exception:\n    pass\n\n__id__ = \"probe\"\n__name__ = \"Probe\"; __version__ = \"1.0\"\n__description__ = (\n    \"first \"\n    \"second\"\n)\n__requirements__ = [\n    \"requests\",  # comment\n    \"pillow\",\n]\n__min_version__ = \"12.0.0\"\n\ndef setup():\n    __id__ = \"inner\"\n\nclass Plugin:\n    __author__ = \"inner\"\n";
        assert_eq!(get(source).unwrap(), ["id=probe", "name=Probe", "version=1.0", "description=first second", "requirements=requests,pillow", "app_version=>=12.0.0"]);
        assert_eq!(get(&source.replace('\n', "\r\n")), get(source));
    }

    #[test]
    fn strings() {
        assert_eq!(get(r#"__name__ = 'it\'s \u0444 \d \x41' r"\n" """a"b""""#).unwrap(), [r#"name=it's ф \d A\na"b"#]);
        assert_eq!(get("__name__ = '''''' # end").unwrap(), ["name="]);
        assert_eq!(get("__name__ = 'one\\\ntwo'\n__name__ = \"three\"").unwrap(), ["name=three"]);
        assert_eq!(get("__requirements__ = []").unwrap(), ["requirements="]);
        assert_eq!(get("__app_version__ = '>=2'\n__min_version__ = '1'\n").unwrap(), ["app_version=>=2"]);
    }

    #[test]
    fn only_plain_strings_are_taken() {
        for value in ["1", "None", "f'a'", "b'a'", "'a' + 'b'", "'a',", "('a',)", "'a'.upper()", "['a', 1]", "'a' if x else 'b'", "'\\N{DASH}'", "'\\ud83d'", "x", "('a'"] {
            assert_eq!(get(&format!("__id__ = {value}\n")), None, "{value}");
        }
        for source in ["__id__: str = 'a'", "__id__ == 'a'", "__id__ = __name__ = 'a'", "__id__ = 'a'; run()", "\u{feff}__id__ = 'a'", "x = ')\n", "x = )", "x = \"\"\"open", "if x:\n    a\n  b\n", "a \\"] {
            assert_eq!(get(source), None, "{source}");
        }
    }

    #[test]
    fn only_the_top_level_counts() {
        assert_eq!(get("if x: __id__ = 'a'\nprint(__id__)\nf(\n__id__\n='a')\n\t__id__ = 'b'\n").unwrap(), [""; 0]);
        assert_eq!(get("").unwrap(), [""; 0]);
        let deep = format!("__id__ = 'probe'\nx = {}1\n__name__ = 'Probe'\n__author__ = '{}'\n", "-".repeat(200_000), "a".repeat(70_000));
        assert_eq!(get(&deep).unwrap(), ["id=probe", "name=Probe"]);
    }
}
