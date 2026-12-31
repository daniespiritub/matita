# Matita · Design system

Derived from the shipped build (2026-12-14). Direction: the category standard executed at full craft — modern, clean, professional (references: Google Files, Google Docs, Notion). Illustrated metaphors were tried and rejected; do not reintroduce them.

## Principles
- The document and the task are the subject; the interface recedes.
- Colour is meaningful and confident, never dull (user, 2026-12-30: "nada apagado ni desenfocado"): one cobalt accent for primary actions, selection and links; document-type hues as **solid** tiles with white letters/icons (format badges, family icon squares); chosen states always carry a clear cobalt tint, never a grey.
- Crisp: every bitmap the UI draws (page thumbnails, chart previews, slide charts) is rendered at the pixels it occupies, never stretched.
- Every icon is paired with a text label; every touch target is ≥ 48 dp (rows ≥ 80 dp in simple mode).

## Colour (Material roles, `ui/theme/Theme.kt`)
| Role | Light | Dark |
|---|---|---|
| background / surface | #F6F7F9 | #0D0E11 |
| surfaceContainerLowest (cards, groups) | #FFFFFF | #1A1C21 |
| surfaceContainerHigh (search pill) | #E5E6EB | #25272C |
| primary (accent) | #3451D1 | #9DAFFF |
| primaryContainer ("continue" card) | #E2E7FF | #2B3D9E |
| secondaryContainer (selected chips, tabs, tonal buttons) | #E0E6FF | #263569 |
| onSurface / onSurfaceVariant | #15171B / #5A5E67 | #E7E8EC / #A9ADB6 |
| outlineVariant (hairlines) | #DDDEE3 | #2E3036 |

Document families (badges, create cards): text #3451D1, sheet #1B8A57, slides #C2541F, PDF #D23F3F, image #7A4DD6, other #5B6270 — each keeps white text at ≥ 4.5:1, so badges and family icon squares are solid fills with white. All Material roles are set (inverse surface, scrim, containers): nothing falls back to the default lilac. High-contrast variants replace text with pure black/white.

## Type
Figtree (variable, SIL OFL 1.1, bundled) across the whole Material scale. Headlines 700 with slight negative tracking; titles 600; body 400 (bodyLarge 25 sp line height); labels 500–600. Always `sp`, scaled by the system setting × in-app text size (simple mode × 1.12).

## Shape & depth
Corners: 8 / 12 / 16 / 22 / 28 dp (extraSmall → extraLarge). Groups and cards 20–22 dp, icon squares 30 % of their size, search pill fully rounded. Flat, tonal surfaces; no drop shadows (FAB elevation 0) — except the editors' **floating toolbar**: a 32 dp capsule inset 12 dp from the edges, white (light) / surfaceContainerHigh (dark), 1 dp hairline and a soft 6 dp shadow, over the document backdrop (surfaceContainer, which the editor Scaffold also uses so there is no seam). Active toolbar buttons are capsules in primaryContainer.

## Components (`ui/common/Components.kt`)
- **IconSquare**: outlined icon (50 % of the square) on neutral `surfaceContainerHigh`, or white on the solid family colour for document types; `selected` adds a 2 dp primary ring (pinned tools).
- **ActionGroup + BigActionRow**: one white rounded surface, rows of icon square + title (titleLarge) + hint + chevron, inset hairline dividers (84 dp). Simple-mode home and the guides list.
- **ContinueCard**: the last document as a row (badge, name, "opened …", chevron) on primaryContainer. No label above it.
- **CreateCard**: white card, family-tinted icon square, titleSmall label.
- **ToolTile**: icon square 56 dp + label; long-press pins (advanced mode).
- **FormatBadge**: 48 dp, 12 dp corners, solid family colour, extension in bold white labelLarge.
- Search: filled pill on surfaceContainerHigh, no indicator line.
- **ToolStart**: first state of a tool that needs a file (PDF tools, OCR, scanner without camera permission): neutral 72 dp icon square, headlineSmall title, one-sentence bodyLarge explanation, one full-width primary button (optional outlined secondary). Centred, max 480 dp.
- **Settings groups**: `ActionGroup(dividerInset = 16.dp)` holding radio rows, switch rows and `LinkRow`s (neutral outlined icon, bodyLarge label, chevron or open-in-new for browser links; destructive rows in `error`). Explanations go under the group as footers (bodyMedium, onSurfaceVariant), never as loose paragraphs between controls. Slider step ticks hidden.
- **Document "paper"** (text editor, sheet cells, slides): always white, whatever the app theme. Sheet grid lines are 1 px #DADCE0 drawn on the right/bottom edge only; the active cell gets a 2 dp primary border; selected row/column headers a 10 % primary tint.

- **Template gallery** («Nuevo», `ui/home/TemplateGallery.kt`): segmented Textos / Hojas / Presentaciones; adaptive grid of white cards (14 dp corners, hairline, 3 dp shadow) whose pictures are drawn from the real document (text: the app's page engine; sheets: the grid's own cells; slides: the slide renderer) at the card's pixels; blank first, shown as a family-tinted «+». The whole card (picture, name, hint) is one tap target. Templates (`engine-office/templates/Templates.kt`) are made by the engines in the person's language; slide styles carry their own design on the master (bands, circles, accent rule).

## Layout
16 dp side gutter; 12 dp between stacked groups; section titles titleMedium onSurfaceVariant with more space above than below. Content width capped at 720 dp (simple) and 840 dp (balanced/advanced/library) and centred on wide windows. Edge-to-edge with horizontal safe-drawing insets.

## Icons
Material Icons, Outlined family only (filled only for an "on" state such as a starred favourite). Scanner = CropFree, read = AutoStories, convert = Article.

## Logo
A glossy white 3D lowercase "m" whose last stroke is a sharpened pencil (wood, amber lead), on a cobalt gradient #3F56EB to #3649CC. The only object with volume and shading in the brand: the interface itself stays flat.

- Source: `tools/logo/logo3d.py` (Blender) renders the layers; `tools/logo/make_logo.py` writes the adaptive icon (`mipmap-*/ic_launcher_foreground.webp`, `drawable/ic_launcher_background.xml`), the one-colour themed icon (`drawable/ic_launcher_mono.xml`) and `docs/img/logo-matita.png`. `tools/make_store_listing.py` then makes the store images.
- One-colour uses (themed icons, stamps, print) take the flat drawing, never a tinted render.
- Never stretch it, recolour it or place the letter without its shadow on white.

## Motion
Fades between screens; instant when "reduce animations" is on (app setting or system).
