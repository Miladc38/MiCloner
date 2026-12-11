# 03 — UI design research for the App Cloner (Jetpack Compose, M3 Expressive)

Researched 2026-12-05. Versions were read from Maven Central / Google Maven metadata and the AndroidX release page on that date. Anything I did not open myself is marked *(not verified)*.

---

## TL;DR

- **Stack:** Compose BOM `2026.12.00`, `material3` **1.5.0 stable** (released Nov 18 2026; it brings M3 Expressive components out of alpha). Wrap the app in `MaterialExpressiveTheme` with `MotionScheme.expressive()`.
- **Agent skills to install** (these are the GitHub "skills" for UI): Google's official **`android/skills`** (edge-to-edge, adaptive layouts, Compose performance), **`sanikantv/m3-expressive-skill`** (M3E Compose code checked to compile, with API status per version), **`NI3singh/android-compose-design-skill`** (helps avoid the generic "AI default" Android look), and Anthropic's **`anthropics/skills` → frontend-design** for design process and restraint.
- **Look:** a "Persian lapis + turquoise" brand palette (dynamic color available as a toggle), **Vazirmatn** variable font for both Persian and Latin text, expressive shapes reserved for app icons and the main action, spring motion everywhere inside a screen, and **one** hero moment: the icon "splitting" into its twin when a clone is created.
- **Key libraries:** Haze 2.2.0 (blur/glass), Kyant Backdrop 2.0.2 (liquid glass), Lottie 6.7.1, compose-shimmer 1.5.0, colorpicker-compose 1.3.0, easycrop 0.1.1 / CanHub cropper 4.7.0, Coil 3.6.3, MaterialKolor 5.0.1, Reorderable 3.1.0, Accompanist DrawablePainter 0.37.3. All Apache-2.0 or MIT.

---

## 1. GitHub "skills" that steer AI agents toward good UI

| Repo | License | What it is | Use for us |
|---|---|---|---|
| [android/skills](https://github.com/android/skills) | Apache-2.0 | **Official Google** Android agent skills (10.9k★). Follows the agentskills.io SKILL.md standard. Folders include `jetpack-compose/adaptive`, `jetpack-compose/jetpack-compose-performance`, `jetpack-compose/migration`, `system/edge-to-edge`, `navigation`, `performance`, `security`. Install with `/plugin marketplace add android/skills` or `android skills add --all`. Google says it targets areas where LLMs underperform, not basic Compose. | Install. Use edge-to-edge, adaptive and performance (a grid of hundreds of app icons needs it). |
| [sanikantv/m3-expressive-skill](https://github.com/sanikantv/m3-expressive-skill) | MIT | M3 Expressive Compose skill. Its 28 code snippets are built in CI against material3 1.5.0-beta02. Includes **API status per version**, deprecations since 1.4.0, `MotionScheme` spring values, all 35 `MaterialShapes` with morphing, and a review/audit mode. Docs: expressive.sanikant.dev | **Primary code skill.** It stops the agent from inventing APIs or getting `@OptIn` wrong. |
| [NI3singh/android-compose-design-skill](https://github.com/NI3singh/android-compose-design-skill) | MIT | Android counterpart to frontend-design. It names the "generic tells" (one accent color on everything, stock Roboto, one corner radius everywhere, stacks of identical cards, symmetric 2×2 grids, the default nav pill, no motion or depth) and teaches how to avoid them while keeping M3 accessibility. Recommended workflow: theme first, then one screen at a time. | **Primary aesthetics skill.** |
| [anthropics/skills — frontend-design](https://raw.githubusercontent.com/anthropics/skills/main/skills/frontend-design/SKILL.md) | see repo | Web-focused, but the process carries over (summarised below). | Design process and restraint. |
| [skydashnet/material-design-3-ui-skill](https://github.com/skydashnet/material-design-3-ui-skill) | MIT | M3 / Material You / M3E: color roles, type roles, shape tokens, elevation, dark theme, dynamic color, picking components by purpose. | Optional reference. |
| [charliesbot/android-design](https://github.com/charliesbot/android-design) | see repo | "Material 3 Expressive design judgment for Jetpack Compose." Adds `android-design-explore`, which renders side-by-side Compose alternatives on a browser board. | Useful for exploring design options. |
| [rock3r/android-ux-skills](https://github.com/rock3r/android-ux-skills) | see repo | Motion skills (`animate-compose`, `review-android-motion`, `improve-android-motion`) built on 34 shared rules plus a project `MOTION.md`. | Use for the motion pass. |
| [hamen/material-3-skill](https://github.com/hamen/material-3-skill) | MIT | M3 across Compose, Flutter and web, with a compliance audit. | Alternative. |
| [abhixv/google-m3-expressive-design-skill](https://github.com/abhixv/google-m3-expressive-design-skill) | — | M3E design specs: 30 type styles, 10-step corner scale, 7 tactics. | Spec lookup. |
| Others found (not opened) | | gdlbo/material-skill, Sergio-CVM00/android-design-skills, tawhidmonowar/android-design-skills, mfskys/md3e-skill, JusDots-Devs/m3e-skill, dinoy-raj/material-3-expressive-skill | *(not verified)* |

### Key principles distilled from these skills

**From frontend-design (Anthropic):**
- Base the design on the subject. Distinctive choices come from the product's own world, not from defaults.
- Write a token plan **before** writing code: 4–6 named hex colors, typefaces and their roles, a layout sketch, and principles. Then check the plan against the brief and revise anything that looks like a default.
- **Put your boldness in one place.** Make one element the memorable thing and keep the rest quiet ("remove one accessory").
- Motion: one orchestrated moment beats scattered effects. Motion that responds to the user (open, expand, confirm) is welcome. Avoid the generic fade-and-slide on every element.
- Typography carries personality. Use one or two families with a deliberate scale. Avoid ALL-CAPS labels, unnecessary eyebrow labels, and accenting a single word.
- Copy: sentence case and active verbs, and an action keeps its name through the whole flow ("Clone" → "Cloned"). Empty states invite action. Errors say what happened and how to fix it.
- Quality floor: accessible contrast, respect for reduced motion, visible focus.

**From M3 Expressive (via sanikantv, quoting Google's launch post m3.material.io/blog/building-with-m3-expressive):**
- M3E is an evolution of M3, not "M4". It was backed by 46 studies with more than 18,000 people, and key elements were spotted **up to 4× faster**. Every expressive choice should help people find what matters.
- **Seven tactics:** (1) variety of shapes, (2) rich, nuanced color with surface tones, (3) typography to guide attention (emphasized styles), (4) containment for emphasis, (5) fluid spring motion and morphs, (6) component flexibility, (7) **combine tactics for hero moments, only one or two per product**.
- Patterns seen in Google's examples: selection changes **shape and color**. **Morph, don't swap.** Shape contrast marks the primary action. Tertiary is reserved for one key accent. "Wavy means working." One huge emphasized headline per screen. Bold full-bleed color only on hero screens; utility screens stay calm. **Abstract shapes go on images and avatars, never on text containers.** Test with several dynamic schemes, light and dark, and at 200% font scale.

**From android-compose-design (NI3singh):** build on M3 rather than against it. Give color a dominant story with restrained accents and real tonal depth. Replace Roboto. Treat corner radii as a language. Give each screen a focal point instead of a column of equal cards. Use depth (gradients, translucency, blur, grain). Keep 48 dp touch targets and both themes.

---

## 2. Material 3 Expressive in Compose: current state

Source: [AndroidX compose-material3 releases](https://developer.android.com/jetpack/androidx/releases/compose-material3) (opened 2026-12-05).

| Artifact | Version |
|---|---|
| `androidx.compose:compose-bom` | **2026.12.00** |
| `androidx.compose.material3:material3` | **1.5.0 stable** (Nov 18 2026). 1.6.0-alpha02 released Dec 2 2026 |
| `androidx.compose.animation` | 1.14.0-alpha02 (latest on Maven, alpha) |
| `androidx.graphics:graphics-shapes` | 1.1.0 (RoundedPolygon / Morph behind `MaterialShapes`) |
| `androidx.navigation3:navigation3-runtime` | 1.3.0-alpha06 |
| `androidx.core:core-splashscreen` | 1.2.0 |

**What 1.5.0 makes stable** (from its release notes): `ToggleButton` family with shape morphing, `SplitButton`, `ButtonGroup` (adaptive width squish, overflow), expressive `TextField` styles (`TextFieldDefaults.roundedShape`, `tonalColors()`, labels inside or cutout), chips with shape-morphing selection, `SelectableDropdownMenuItem` / `CheckableDropdownMenuItem`, `VibrantTimePickerDialog`, a standalone `Scrim`, wavy linear and circular progress, and a new `material3-ripple` artifact with inset focus rings. Behavior changes to note: `Slider` moves to a stateful API, `TopAppBarDefaults` scroll behaviors take a `ScrollableState` (`isAtTop` → `isAtStart`), and `LocalMotionScheme` is deprecated in favor of `MaterialTheme.motionScheme`. Per the sanikantv skill, as of beta02 only `LoadingIndicator`, `MaterialShapes` and a few helpers still need `@OptIn(ExperimentalMaterial3ExpressiveApi::class)`.

**Icons:** since material3 1.4.0, `material-icons-extended` is no longer recommended. Use **Material Symbols** vector drawables from fonts.google.com/icons (Android tab), or one of the icon libraries in §4.

**Shapes:** `MaterialShapes` gives 35 shapes (Cookie4/7/9/12, Clover, Sunny, VerySunny, Pill, Gem, Flower, Puffy, Burst, SoftBoom, Ghostish, Arch, Slanted…). Use `.toShape()` to clip, and graphics-shapes `Morph` to animate between two shapes. The corner scale now includes `largeIncreased`, `extraLargeIncreased` and `extraExtraLarge` (1.6 adds `Shapes.full/none`).

**Motion (spring physics):** `MaterialExpressiveTheme(motionScheme = MotionScheme.expressive())`. Values below are (damping / stiffness), from [the skill's motion.md](https://raw.githubusercontent.com/sanikantv/m3-expressive-skill/main/skills/m3-expressive-compose/references/motion.md):

| Spec | Expressive | Standard | Use |
|---|---|---|---|
| fastSpatial | 0.6 / 800 | 0.9 / 1400 | switch thumb, icon, chip |
| defaultSpatial | 0.8 / 380 | 0.9 / 700 | size, position, corner, morph |
| slowSpatial | 0.8 / 200 | 0.9 / 300 | full-screen containers |
| fast/default/slowEffects | 1.0 / 3800, 1600, 800 | same | color and alpha (never overshoot) |

Rules: spatial specs for movement and shape, effects specs for color and alpha. Inside a screen use springs and don't convert them to tweens. Tweens are still fine for screen-to-screen transitions. Springs follow the system "remove animations" setting automatically.

**Dynamic color:** `dynamicLightColorScheme/dynamicDarkColorScheme(context)` on API 31+. For a brand seed or a per-clone seed (for example, tinting a clone card from its icon's dominant color), use **MaterialKolor** (`rememberDynamicColorScheme(seedColor, isDark, style = PaletteStyle.Expressive/TonalSpot/Vibrant…)`).

**Typography:** every role has an `*Emphasized` twin (`displayLargeEmphasized` etc.) with the same size and line height and a heavier or wider font. With a variable font, emphasis can change weight (and width, where the font has that axis).

---

## 3. Beautiful open-source Compose apps to learn from

Licenses and release tags below were read from the GitHub pages. **Most are GPL-3.0: study them for ideas, but don't copy code into a closed-source app.**

| App | License / latest | What makes it look good, and what to borrow |
|---|---|---|
| [Seal](https://github.com/JunkFood02/Seal) | GPL-3.0 · v1.13.1 | A model "Material You done right" utility. Users choose a seed color or wallpaper colors, with a palette-style preview grid. Large top app bars, roomy preference lists with icon leading slots, an AMOLED option, and polished bottom sheets. **Borrow:** the theme picker screen with swatch "dots" and live preview. |
| [Read You](https://github.com/ReadYouApp/ReadYou) | GPL-3.0 · 0.16.2 | Probably the most refined Material You reader. Very deep personalization (fonts, sizes, card styles), big expressive headlines, generous whitespace, tonal surfaces instead of shadows, smooth shared transitions. **Borrow:** settings structured as a few big tonal "group cards", and a live preview at the top of each customization screen. |
| [Droid-ify](https://github.com/Droid-ify/client) | GPL-3.0 | Clutter-free F-Droid client. A dense **app list with real app icons** that still reads clean: icon + name + one-line summary, tonal chips for categories. **Borrow:** how to make an app-list row look calm. |
| [Neo Store](https://github.com/NeoApplications/Neo-Store) | GPL-3.0 | F-Droid client with a modern UI. Has **grid and list toggles** for app collections, rounded icon tiles, and an expressive bottom navigation. **Borrow:** the grid-of-installed-apps pattern. |
| [Metrolist](https://github.com/MetrolistGroup/Metrolist) (fork of [InnerTune](https://github.com/z-huang/InnerTune)) | GPL-3.0 · v14.1.0 | Per-screen dynamic color pulled from artwork, a full-bleed hero player, a mini-player morphing into the full player. **Borrow:** extracting a seed color from the **app icon** to tint the clone editor (same technique). |
| [Now in Android](https://github.com/android/nowinandroid) | Apache-2.0 | Google's reference app: clean theming architecture (`core/designsystem`), adaptive navigation, baseline profiles. **Borrow (code allowed):** design-system module structure and theme plumbing. |
| [Image Toolbox](https://github.com/T8RIN/ImageToolbox) | **Apache-2.0** · 4.2.0 | One of the most "expressive" Compose apps: shape-morphing buttons, wavy progress, a huge tool grid with icon shapes, crop/draw/filter editors, Monet theming with many palette styles. Closest match to our **icon editor**, and its license is permissive. **Borrow:** the crop UI and the shape-mask picker for icons. |
| [Lawnchair](https://github.com/LawnchairLauncher/lawnchair) | see repo | Launcher with Material You: **icon shape** customization (squircle, teardrop, cylinder…), themed monochrome icons, icon packs. **Borrow:** the icon-shape picker and the themed-icon preview. |
| [Shizuku](https://github.com/RikkaApps/Shizuku) | custom (see repo) | Plain but trusted. Its value to us is the **privileged-API pattern**: the permission and onboarding flow ("start via wireless debugging") with step cards. **Borrow:** the onboarding steps UX. |
| [Canta](https://github.com/samolego/Canta) | LGPL-3.0 | Shizuku-based app manager with a **list of installed apps** plus filters and badges (system, user, recommended). **Borrow:** the filter-chip row and app badges. |
| [Obtainium](https://github.com/ImranR98/Obtainium) | GPL-3.0 | Flutter, not Compose, but a well-known Material You app-list utility. Reference only. |
| [Keyguard](https://github.com/AChep/keyguard-app) | custom | Very polished Compose Multiplatform app with expressive lists and good use of tonal surfaces. |
| "Hello-Kotlin" | — | I could not find a repo by this name. Skipped. |

Common traits of the good-looking ones: tonal surface layering instead of shadows, one large headline per screen, real content (icons, artwork) carrying the color, roomy grouped settings, live previews when customizing, AMOLED black as an option, and springs on every state change.

---

## 4. Useful Compose libraries (versions from Maven, 2026-12-05)

| Purpose | Library | Coordinates / version | License |
|---|---|---|---|
| Blur / frosted glass | [chrisbanes/haze](https://github.com/chrisbanes/haze) (docs: chrisbanes.github.io/haze) | `dev.chrisbanes.haze:haze:2.2.0` + `haze-blur`, `haze-blur-materials`, `haze-glass` (all 2.2.0; keep the same version). Android API 23+ (real blur via RenderNode on 31+). 2.0 changed the API; see "Migrating to Haze 2.0". | Apache-2.0 |
| Liquid glass (iOS-26-like) | [Kyant0/AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass) ("Backdrop") | `io.github.kyant0:backdrop:2.0.2` | Apache-2.0 |
| Lottie | [airbnb/lottie-android](https://github.com/airbnb/lottie-android) | `com.airbnb.android:lottie-compose:6.7.1` | Apache-2.0 |
| Shimmer loading | [valentinilk/compose-shimmer](https://github.com/valentinilk/compose-shimmer) | `com.valentinilk.shimmer:compose-shimmer:1.5.0` | Apache-2.0 |
| Placeholder (M3) | fornewid placeholder | `io.github.fornewid:placeholder-material3:2.0.0` | *(license not verified)* |
| Color picker (HSV wheel, brightness/alpha sliders, pick a color from an image) | [skydoves/colorpicker-compose](https://github.com/skydoves/colorpicker-compose) | `com.github.skydoves:colorpicker-compose:1.3.0` | Apache-2.0 |
| Seed → full M3 scheme | [jordond/MaterialKolor](https://github.com/jordond/MaterialKolor) | `com.materialkolor:material-kolor:5.0.1` | MIT |
| Image crop (pure Compose) | [mr0xf00/easycrop](https://github.com/mr0xf00/easycrop) | `io.github.mr0xf00:easycrop:0.1.1`. Has circle/rect/custom shape masks and aspect lock. Small and not very active; check maintenance before relying on it. | Apache-2.0 |
| Image crop (mature, View-based) | [CanHub/Android-Image-Cropper](https://github.com/CanHub/Android-Image-Cropper) | `com.vanniktech:android-image-cropper:4.7.0` (published under the vanniktech group) | Apache-2.0 |
| Image loading | [coil-kt/coil](https://github.com/coil-kt/coil) | `io.coil-kt.coil3:coil-compose:3.6.3` (add a custom fetcher for `PackageManager` icons) | Apache-2.0 |
| Drawable → Painter (app icons, adaptive icons) | Accompanist DrawablePainter | `com.google.accompanist:accompanist-drawablepainter:0.37.3` | Apache-2.0 |
| Drag to reorder (clone list, home grid) | [Calvin-LL/Reorderable](https://github.com/Calvin-LL/Reorderable) | `sh.calvin.reorderable:reorderable:3.1.0` | Apache-2.0 |
| Icons: Lucide / many sets | [composablehorizons/compose-icons](https://github.com/composablehorizons/composeicons) | `com.composables:icons-lucide-android:2.2.1` (also `icons-lucide-cmp`) | MIT |
| Icons: Phosphor | adamglin phosphor | `com.adamglin:phosphor-icon:1.0.0` | *(not verified)* |
| Icons: Material Symbols | Google | Download vector XMLs from fonts.google.com/icons. Rounded style, fill axis 0→1 for selected states | Apache-2.0 |
| Shapes / morph | AndroidX graphics-shapes | `androidx.graphics:graphics-shapes:1.1.0` | Apache-2.0 |
| Privileged APIs | Shizuku API | `dev.rikka.shizuku:api:13.1.5` | see repo |

Curated lists: [jetpack-compose/jetpack-compose-awesome](https://github.com/jetpack-compose/jetpack-compose-awesome) (opened, active).

---

## 5. Proposed design direction: "Āyineh" (آینه, *mirror*)

**Concept.** A clone is a reflection of the original app. The visual language is **pairs and reflections**: an original and its twin, a soft mirrored glow, and the icon splitting in two. The palette is Persian heritage colors (lapis and turquoise tilework) rather than a stock Material violet, which keeps it distinctive and fits a Persian-first audience. Following the frontend-design rule, boldness goes into **one** place, the clone moment. Everything else stays calm and tonal.

### Palette (brand scheme; "Use wallpaper colors" toggle, default off)

| Token | Hex | Role |
|---|---|---|
| Lapis (seed / primary) | `#2E4AA8` | primary actions, selected states |
| Firouzeh (turquoise) | `#14A39A` | **tertiary: the one key accent** (Clone FAB, "cloned" badge) |
| Saffron | `#F0A43A` | rare highlight only: hero burst particles, "new" dot. Never on text |
| Porcelain (light bg) | `#F6F7FB` | light surface base (cool, deliberately *not* cream) |
| Midnight Lapis (dark bg) | `#0E1222` | dark surface base (a tinted blue-black, not #111) |
| Pure black | `#000000` | optional AMOLED mode |

Generate the full 36-role scheme with MaterialKolor from Lapis using `PaletteStyle.Expressive` (or `TonalSpot` for a calmer look), then override tertiary with Firouzeh. In the **clone editor only**, re-seed the local theme from the app icon's dominant color (Palette API) so each app's editor takes on that app's colors, the same technique Metrolist uses with artwork. Check contrast in light, dark, AMOLED and two wallpaper schemes.

### Typography

- **Vazirmatn** ([rastikerdar/vazirmatn](https://github.com/rastikerdar/vazirmatn), OFL-1.1, latest v33.003, also on Google Fonts) as a single **variable** font file (wght 100–900) for both Persian and Latin. Its Latin glyphs are designed to match, so mixed fa/en text such as app names stays harmonious.
- Scale: the M3 baseline sizes. `*Emphasized` roles map to weight 800 (Vazirmatn has no width axis, so emphasis is weight only). Body 400, labels 500, titles 600.
- Add about 10–15% line-height for Persian body text, because Arabic-script ascenders and descenders need room. Use `LineHeightStyle(trim = None)` and `PlatformTextStyle(includeFontPadding = false)`.
- Digits: show Persian digits (۰–۹) in the fa locale for counts and sizes, using `NumberFormat` for the locale. Keep package names and versions in Latin LTR (wrap them in `\u2068…\u2069` isolates).
- Use one huge emphasized headline per screen only, such as the app name in the editor. No ALL-CAPS labels (meaningless in Persian anyway).

### Shape language

- **App icons:** masked in an M3E shape the user chooses (Cookie9, Sunny, Squircle-like `RoundedPolygon`, Circle). This is where abstract shapes belong, never on text containers.
- Containers: `extraLarge` (28 dp) for cards and sheets, `large` for list groups, full pill for chips and the floating toolbar.
- **Shape contrast for the primary action:** the Clone FAB is a rounded square (`LargeFloatingActionButton`, tertiary container) next to a pill floating toolbar.
- Selection = shape + color: a selected grid tile morphs from a rounded square to a Cookie shape and gains a primary container.

### Motion

- `MotionScheme.expressive()` globally. For dense settings, wrap that subtree in `MotionScheme.standard()`.
- **Hero moment: "the split."** When the user taps Clone, the original icon (in its mask) scales up, then **splits into two copies**: the twin slides out with a defaultSpatial spring and its mask **morphs** (`Morph(Circle → Cookie9)`). A wavy circular progress ring runs while the clone is being built, then flattens into a check. Optionally a small Lottie saffron sparkle. This is the only celebratory animation in the app.
- Grid → editor: a shared-element transition (`SharedTransitionLayout` + `sharedElement`) on the icon, so the icon flies into the editor header.
- Lists: `Modifier.animateItem(placementSpec = motionScheme.defaultSpatialSpec())`. Long-press drag-reorder with Reorderable, with a slight scale-up and tonal lift while dragging.
- Predictive back enabled. Honor "remove animations" (automatic with springs).

### Screens

**1. Home: installed apps grid**
- `LargeFlexibleTopAppBar` titled "برنامه‌ها", collapsing on scroll. Below it, a rounded search field (`TextFieldDefaults.roundedShape`, tonal) and a filter chip row: همه / کاربر / سیستم / کلون‌شده.
- Adaptive grid (`GridCells.Adaptive(88.dp)`): icon in the user's mask (56 dp) with a two-line app name below. Cloned apps carry a small turquoise "twin" badge (two overlapping dots) on the icon's corner.
- Loading uses shimmer placeholders shaped like icon tiles.
- Bottom: a `HorizontalFloatingToolbar` (Home · Clones · Settings) with **Haze blur** behind it so the grid scrolls underneath. A FAB appears only on the Clones tab ("کلون جدید").
- Top: optional Shizuku status pill (green dot "متصل"), which opens the onboarding sheet when disconnected.

**2. Clone editor (live icon preview)**
- Header: a large live preview of the **launcher look** on a mini wallpaper card. The original and clone sit side by side, and the clone updates instantly as settings change. The screen re-seeds its colors from the icon.
- Sections as tonal group cards:
  - **Name:** text field with the app name prefilled plus a suffix suggestion ("۲").
  - **Icon:** a connected `ButtonGroup` with `ToggleButton`s to pick the mask shape (Circle / Squircle / Cookie / Sunny). A color badge overlay (dot or number) with colorpicker-compose (wheel plus a few preset swatches in brand tones). Hue shift / tint slider (stateful `Slider`). "Choose from gallery" → crop with easycrop to a circle or square mask. Monochrome themed-icon toggle.
  - **Behavior:** toggles for separate storage, notifications, and any other clone options (to be filled from the feature research).
- Primary action: a large pill "ساخت کلون" fixed at the bottom (Button size Large, tertiary), which triggers the hero split.

**3. Clones list**
- Segmented list items (expressive `ListItem`): icon, clone name, a small "from: original app" line, and storage size in Persian digits.
- Swipe actions (launch / delete), long-press for multi-select with a `HorizontalFloatingToolbar` of bulk actions, and drag-reorder.
- Empty state: an illustration of a mirrored icon with "هنوز کلونی نساختی — یک برنامه را انتخاب کن" and a button to the grid.

**4. Settings**
- Grouped tonal cards in the style of Read You and Seal:
  - **Appearance:** theme (system / light / dark), AMOLED black, wallpaper colors toggle, accent swatches (Lapis, Firouzeh, Saffron, Rose, Forest) with a live mini preview, default icon mask.
  - **Language:** فارسی / English.
  - **Shizuku / permissions:** status and re-run onboarding.
  - **Backup & restore**.
  - **About** (licenses screen; required if using Apache/OFL assets).
- Use `MotionScheme.standard()` here.

### RTL / Persian

- Persian is the default locale and RTL is automatic in Compose (`LocalLayoutDirection`). Set `android:supportsRtl="true"` and use per-app language (`AppCompatDelegate.setApplicationLocales` + `locales_config.xml`).
- Use `start/end` everywhere (never left/right). Mirror directional icons (back, chevrons, progress direction) with `autoMirror = true` on ImageVectors. Don't mirror logos, media controls or the original app icons.
- Package names, versions and file paths are forced LTR (`TextDirection.Ltr` or Unicode isolates).
- Test with fa and en, at font scale 200%, and with pseudo-locale `ar-XB`.

### Dark mode

- Dark is a first-class mode: Midnight Lapis surfaces, `surfaceContainer*` tonal steps for depth (no shadows), plus an AMOLED toggle that sets the background and surface to pure black while keeping containers as tonal steps.
- In dark mode, use a slightly brighter Firouzeh tone (MaterialKolor handles this) and a subtle radial "reflection glow" behind the editor preview (primary at 12% alpha). This is the one atmospheric effect.
- Edge-to-edge with transparent system bars (see the android/skills `system/edge-to-edge` skill).

### Suggested Gradle (catalog values)

```toml
compose-bom = "2026.12.00"        # material3 1.5.0
haze = "2.2.0"
backdrop = "2.0.2"                # optional liquid glass
lottie = "6.7.1"
shimmer = "1.5.0"
colorpicker = "1.3.0"
materialkolor = "5.0.1"
easycrop = "0.1.1"                # or CanHub 4.7.0
coil3 = "3.6.3"
drawablepainter = "0.37.3"
reorderable = "3.1.0"
graphics-shapes = "1.1.0"
shizuku = "13.1.5"
```

### Agent workflow recommendation
1. Install `android/skills`, `sanikantv/m3-expressive-skill` and `NI3singh/android-compose-design-skill` into the project's `.claude/skills` (or the equivalent for the agent you use).
2. Theme first (Color / Type / Shape / Motion in `core/designsystem`), then one screen at a time, in line with NI3singh's workflow.
3. After each screen, run the m3-expressive-skill **review mode** and check light, dark, AMOLED, two wallpaper schemes, fa/en and 200% font scale.

---

## Sources opened
- https://raw.githubusercontent.com/anthropics/skills/main/skills/frontend-design/SKILL.md
- https://github.com/android/skills
- https://github.com/sanikantv/m3-expressive-skill (+ references/motion.md, references/expressive-design.md)
- https://github.com/NI3singh/android-compose-design-skill
- https://developer.android.com/jetpack/androidx/releases/compose-material3
- https://chrisbanes.github.io/haze/latest/
- GitHub repo pages (license and description): haze, lottie-android, compose-shimmer, colorpicker-compose, Android-Image-Cropper, easycrop, coil, AndroidLiquidGlass, Reorderable, MaterialKolor, composeicons, Seal, ReadYou, Droid-ify, Neo-Store, Metrolist, InnerTune, nowinandroid, Lawnchair, Shizuku, ImageToolbox, Canta, keyguard-app, Obtainium, vazirmatn, jetpack-compose-awesome
- Maven Central / Google Maven `maven-metadata.xml` for every version listed
- Search results only (not opened): skydashnet, charliesbot, rock3r, hamen, abhixv, gdlbo, Sergio-CVM00, tawhidmonowar, mfskys, JusDots-Devs, dinoy-raj skill repos

## Gaps / caveats
- Star counts weren't collected (GitHub API was rate-limited). The license column comes from the GitHub page header.
- Maven `<release>` gives the newest published version, which can be a pre-release. All library versions listed are stable except navigation3 and compose-animation, which are marked alpha.
- Lawnchair, Shizuku and Keyguard licenses show as custom/unknown on the page header. Check them before reusing code.
- The descriptions of "what makes each app look good" in §3 come from the apps' known designs plus their repo descriptions. I did not open screenshots of each app this session.
