# reader-ir

A progressive, capability-negotiated e-book Intermediate Representation (IR), compact binary codec (`RBIR`), and multi-format parser framework in pure Rust.

## Features

- **Multi-format parsing**: EPUB (2 & 3), AZW3/KF8 & MOBI (including PalmDOC and HUFF/CDIC decompression), Markdown, and TXT (with CJK/English chapter detection).
- **Capability negotiation (`RendererCapabilities`)**: Declare what your host renderer supports (`supports_svg`, `supports_math`, `max_table_columns`). `reader-ir` emits native `Block::Svg`, `Block::Math`, and `Inline::Math` nodes when supported, or sets a structured `FallbackReason` so your app can seamlessly switch to a compatibility renderer (e.g. WebView).
- **Compact binary codec (`RBIR` v2)**: Fast zero-dependency binary serialization for FFI/JNI/WASM boundaries (Android Compose, iOS, GPUI, Tauri, etc.).
- **Optional `resvg` rasterizer (`render` feature)**: Theme-aware SVG → PNG and V1 Presentation MathML/LaTeX → PNG rendering powered by `resvg`.

## Cargo Features

| Feature | Default | Description |
| --- | --- | --- |
| `parser` | Yes | Enables all format frontends (`epub`, `mobi`, `markdown`, `txt`) |
| `epub` | via `parser` | EPUB 2/3 container, OPF, NCX/NAV, XHTML + CSS parser |
| `mobi` | via `parser` | MOBI/AZW3 PalmDOC & HUFF/CDIC decompressor + HTML parser |
| `markdown` | via `parser` | Markdown parser with `$...$` / `$$...$$` LaTeX math |
| `txt` | via `parser` | Plain-text parser with encoding & chapter detection |
| `render` | No | Optional `resvg`-based SVG & MathML/LaTeX → PNG renderer |

For zero-dependency IR types and `RBIR` binary codec only:

```toml
[dependencies]
reader-ir = { version = "0.1", default-features = false }
```

## Quick Start

```rust
use std::path::Path;
use reader_ir::{OpenedBook, RendererCapabilities};
use reader_ir::codec::{encode_chapter, encode_manifest};

fn main() -> Result<(), String> {
    let caps = RendererCapabilities {
        supports_svg: true,
        supports_math: true,
        max_table_columns: 5,
    };

    let mut book = OpenedBook::open_with_caps(Path::new("book.epub"), None, caps)?;
    let manifest_bytes = encode_manifest(book.manifest());
    let chapter = book.load_chapter(0)?;
    let chapter_bytes = encode_chapter(&chapter);

    println!("Title: {} ({} bytes manifest, {} bytes ch0)",
        book.manifest().title, manifest_bytes.len(), chapter_bytes.len());
    Ok(())
}
```

## License

Dual-licensed under [MIT](LICENSE-MIT) or [Apache-2.0](LICENSE-APACHE), at your option.
