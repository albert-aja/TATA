# 13 — Hardware, Barcode and Label Recommendations

> Status: **Proposed — recommended defaults, decisions needed (doc 07 register).** Date: 2026-12-12. We do not yet have the pilot factory's real operating conditions (doc 12 §5), so this document recommends **categories, defaults and selection criteria**. Model names are **illustrative candidates** from widely used product lines; availability, price, local support and certification must be checked locally before any purchase, and the final choice follows the hardware validation in the factory (roadmap C2).
> Change types: **ADR** · **DOC** · **CFG** · **BE** (label rendering) · **MOB** (printing).

## 1. Identifiers: internal versus GS1

| | Internal identifier | GS1 identifier (SSCC, GTIN, GS1-128) |
|---|---|---|
| Purpose | Traceability inside our own systems (pallet, lot, bin, item, work order) | Exchange of goods with **external trading partners** who scan or expect GS1 |
| Needs | Nothing external | A GS1 company prefix (membership with the national GS1 organisation) |
| Risk if misused | None | Using SSCC/GTIN numbers **without** an assigned prefix can collide with real numbers of other companies |
| Where needed first | Everywhere | Pallets/cartons leaving to external customers, retailers or 3PLs that require them; finished goods sold with a GTIN barcode |

**Recommendation (decision H-1):**
1. **Phase 2c–5 default: internal identifiers.** Pallet code, lot label and bin label use an internal, human-readable scheme (for example `PAL-<factory>-<yyMM>-<seq>`, `LOT-…`, `BIN-<warehouse>-<bin>`) encoded as **Code 128** (1D) or **QR / Data Matrix** (2D). Nothing requires GS1 for factory-internal and factory-to-own-store flows.
2. **Make the pallet code format pluggable** (`PalletCodeStrategy`: `INTERNAL`, `SSCC18`). The current design text (04 §6) names SSCC-18 as the pallet identity; with this recommendation the schema (`inv.pallet.code UNIQUE`, up to 30 characters) stays the same and only the generator changes. **Check with the 2c work in progress** whether SSCC is already assumed; if so, it must be switchable by configuration. **Status on `main` (`5eb0a9b`):** 2c-2 implemented `Sscc` as the **only** generator and `pms.sscc.company-prefix` defaults to `0614141`, which looks like the sample prefix used in GS1 documentation, not a registered company prefix (to verify). Required fix (roadmap B4c): remove the default so startup fails without a configured prefix when the `SSCC18` strategy is chosen, add `PalletCodeStrategy` with `INTERNAL` as the default, keep already issued codes valid.
3. **Adopt SSCC/GS1-128 only when needed:** an external partner or customer requires it. Then register with GS1 (company prefix), switch the strategy for new pallets, keep old codes valid.
4. **Item GTIN** stays an optional attribute (`item.gtin`); finished goods that go to retail with GTIN labels use the GTIN and lot/expiry as GS1-128/Data Matrix application identifiers (01), (10), (17), (21) — still a printing format, not a database change.
5. **Do not assume** every internal ID needs a GS1 ID; do not print GS1-looking codes without a prefix.

## 2. Label content and formats

| Label | Content (minimum) | Barcode | Typical size |
|---|---|---|---|
| Pallet | Pallet code, factory, content summary (item/lot), date, weight optional, destination optional | Code 128 or QR of the pallet code | 100 × 150 mm (4×6 in) |
| Lot / case | Item code and name, lot number, manufactured and expiry dates, quantity and UoM, supplier lot if received | QR / Data Matrix with item+lot (+serial if serial-tracked); Code 128 of lot for handhelds | 100 × 70 mm or 100 × 50 mm |
| Serial label (per unit) | Serial number, item code, lot, date | Data Matrix or Code 128 of serial | 40 × 20 mm to 60 × 30 mm |
| Bin / rack | Warehouse, bin code, location path | Code 128/QR of bin code | 100 × 40 mm, durable |
| Operator badge (station login) | Name, badge id | QR / Code 128 | card (PVC) |
| Work-order traveller (optional) | WO number, item, qty | QR | A5 / A4 (laser printer, not thermal) |

Rules: human-readable text always printed next to every barcode; each label payload is a short key (code), **never** the whole record; label **templates are versioned** and stored server-side (ZPL for Zebra-class printers, PDF fallback); each print writes `inv.label_print_log` (who, what, template version, reprint flag); reprints are permissioned and marked "REPRINT".

## 3. Selection criteria

| Question | Decides | How to answer (pilot visit) |
|---|---|---|
| Environment: dusty, cold store, humid, outdoors? | Label material and adhesive, printer class, device IP rating | Site walk |
| Label life: weeks (internal pallet) vs years (asset/bin)? | **Direct thermal** (cheap, fades with heat/light/time, short life) vs **thermal transfer** (ribbon, durable, chemical/heat resistant) | Defaults below |
| Volume: labels per day and peak per hour | Desktop (up to about 500–1 000/day), industrial (heavy use), mobile (on-the-spot) | Volumes (doc 12 §5) |
| Where are labels printed: receiving dock, production line, office? | Number and placement of printers; mobile printing | Layout |
| Connectivity: Wi-Fi coverage, dead zones, wired network points, Bluetooth range | Printer interface (Ethernet/Wi-Fi/USB/Bluetooth), offline behaviour | Wi-Fi survey |
| Who prints: operator at handheld, supervisor at PC, server automatically | Mobile and web printing path | Process walk-through |
| Scanner reads: distance, damaged labels, reflective surfaces | 1D vs 2D imager, range | Test with real labels |

## 4. Recommended defaults and candidate categories

### 4.1 Printers
| Need | Default recommendation | Candidate lines (verify locally) |
|---|---|---|
| Pallet and lot labels, short life (days to weeks), receiving and dispatch | **Direct thermal, 4-inch, 203 dpi desktop/light industrial**, Ethernet and USB (Wi-Fi optional) | Zebra ZD421/ZD621, TSC TE200/TE310, Honeywell PC42 |
| Durable labels (bins, racks, serials, chemical/heat, long shelf life) | **Thermal transfer** (wax-resin ribbon on synthetic labels), 300 dpi for small serial/Data Matrix labels | Zebra ZT111/ZT231 or ZD621TT; TSC DA/TE300; Honeywell PX4i |
| High volume (>1 000 labels/day, shift-long use) | Industrial 4-inch printer, Ethernet | Zebra ZT411, TSC MH, Honeywell PM45 |
| Print at the point of work | **Mobile Bluetooth printer** 4-inch or 3-inch, with belt clip | Zebra ZQ511/ZQ521, Honeywell RP4f |
| Language | **ZPL** as the main server-rendered format (works on Zebra and ZPL-emulating TSC/Honeywell models); PDF printing for office laser | — |

Choice rule: start with **one ZPL-capable 4-inch desktop direct-thermal printer per fixed print location** plus **one thermal-transfer printer for durable labels**; add mobile printers only after observing real need.

### 4.2 Scanners and mobile devices
| Need | Recommendation |
|---|---|
| Warehouse/handheld work | **Rugged Android handheld with built-in 2D imager** (1D+2D, QR, Data Matrix, GS1), 5–6 in, IP65+, replaceable battery for a full shift, Android supported for at least 3 years; candidate lines: Zebra TC22/TC27 and MC3x, Honeywell EDA52/CT30, Datalogic Memor. Zebra DataWedge-style intent (doc 02 §10) must be supported by the app (to do in 2d-flows) |
| Light use / supervisors | Ordinary Android phone with the camera scanner (`mobile_scanner`, already in the app) |
| Pallet scanning at distance | Handheld with extended-range imager, or fixed scanner at dock doors (future) |
| Production line / station | **Rugged Android tablet 8–10 in** (Station mode or mobile app, doc 10 §5) with a USB/Bluetooth 2D scanner; or a fixed industrial touch PC/kiosk where the process needs a larger screen |
| Office / admin | Existing PCs, desktop USB 2D scanner |

### 4.3 Network
Wi-Fi survey of receiving, storage, production and dispatch areas; target: **−67 dBm or better at working height**, roaming between access points without session loss; wired Ethernet for fixed printers and kiosk PCs; a separate VLAN for devices; documented dead zones are the places where the **offline mobile app** (not the browser) is mandatory; local internet breakout capacity sized from doc 11 volumes; power and UPS for stations and printers.

## 5. Decisions needed

| # | Decision | Options | **Recommended default** | Effect if undecided |
|---|---|---|---|---|
| H-1 | GS1 now or internal now? | GS1 SSCC now / internal now, GS1-ready | **Internal now, GS1-ready** (§1) | 2c label work stalls |
| H-2 | Barcode symbology | Code 128 only / QR only / both | **Code 128 for handheld codes, QR or Data Matrix for dense labels** | Template design delayed |
| H-3 | Direct thermal vs thermal transfer | per label type (§4.1) | **Pallet/lot: direct thermal; bin/serial: thermal transfer** | Wrong label life |
| H-4 | Printer family | Zebra / TSC / Honeywell | **ZPL-capable 4-inch; pick the family with best local support and spares** | Procurement delayed |
| H-5 | Handheld device | rugged handheld / phone + camera | **Rugged handheld for warehouse, phones for supervisors** | Scan reliability |
| H-6 | Station hardware | tablet / kiosk PC / mobile only | **Tablet + scanner where Wi-Fi is reliable** | Station mode scope |
| H-7 | Device management | MDM product or none | **Deferred (P-4):** vendor selection and procurement wait; requirements and options are evaluated before final pilot acceptance (§8); compensating controls in doc 11 §4.5 | Security gap (doc 11 T5) if never decided |

## 6. Validation before purchase at scale (roadmap C2) — **approved in principle; purchase needs a quotation and a spending cap**
Decisions O-7a and O-7c (2026-12-12): the **small hardware test set** in §7 is approved **in principle** as the only hardware investment for now. **Ordering requires (1) a written quotation and (2) an agreed spending cap** (doc 07 P-6). **No hardware is bought for all factories before pilot validation is signed off.**
Buy the smallest viable set (1–2 handhelds, 1 tablet, 2 printers, 1 label material set), test in the real factory for 1–2 weeks with real labels: scan success rate on damaged/curled labels, print speed and quality, battery per shift, Wi-Fi roaming, adhesive and fading after the factory's storage conditions, Bluetooth pairing stability. Record results; purchase the full fleet only after sign-off.

## 7. Test-set bill of materials and indicative cost (for the quotation request)

**Read this first.** Prices below are **indicative planning ranges** in US dollars, before tax, shipping and import duty, based on general market knowledge of these product classes. They are **not quotations** and were not checked with a local distributor. They exist so that a spending cap can be proposed and a request for quotation prepared. **Replace every figure with real quotes** (at least two, preferably three) before any order.

| # | Item | Qty | Indicative unit (USD) | Indicative subtotal (USD) | Purpose |
|---|---|---|---|---|---|
| 1 | Rugged Android handheld with 2D imager (doc 13 §4.2) | 2 | 700 – 1,400 | 1,400 – 2,800 | Receiving, putaway, count, offline tests; DataWedge-style intent scanning |
| 2 | Spare battery and charging cradle per handheld | 2 | 80 – 200 | 160 – 400 | Full-shift endurance test |
| 3 | Rugged Android tablet 8–10 in | 1 | 500 – 1,100 | 500 – 1,100 | Station mode and mobile app at a station |
| 4 | USB or Bluetooth 2D scanner (for tablet or desk) | 1 | 100 – 300 | 100 – 300 | Station scanning, badge reading |
| 5 | Desktop direct-thermal label printer, 4 in, ZPL-capable, Ethernet and USB | 1 | 350 – 700 | 350 – 700 | Pallet and lot labels |
| 6 | Desktop thermal-transfer label printer, 4 in, ZPL-capable (203 or 300 dpi) | 1 | 600 – 1,500 | 600 – 1,500 | Durable bin and serial labels |
| 7 | Label stock and ribbons for trials (pallet, lot, bin, serial sizes; direct thermal and synthetic) | 1 set | 150 – 400 | 150 – 400 | Adhesion, scan and fading tests |
| 8 | Cases, mounts, cables, power, spare parts | 1 set | 100 – 250 | 100 – 250 | Practicalities |
| | **Base total** | | | **3,360 – 7,450** | |
| | Contingency 10% | | | 340 – 750 | Price movement, extra labels |
| | **Base total with contingency** | | | **about 3,700 – 8,200** | |
| *Optional* | Mobile Bluetooth 4 in printer (test only if point-of-work printing is a real need) | 1 | 600 – 1,000 | 600 – 1,000 | Not in the base set |
| *Optional* | External Wi-Fi survey (if IT cannot do it) | 1 | 300 – 600 | 300 – 600 | Not in the base set |

**Recommended spending cap (a proposal for the product owner to confirm or change): USD 8,500**, covering the base total with contingency and excluding the two optional lines. The cap is the owner's decision; the table only shows what it would buy. A lower cap is possible by testing one handheld and one printer first and adding items later.

**Ways to spend less:** ask distributors for **evaluation or loan units** (common for rugged devices and printers); test on the factory's existing phones for the camera-scanning path first; buy the tablet only after Station mode is demonstrated on a borrowed one; one printer family for both printer types to share spares.

**Quotation process:** send the list in this section (without prices) and the criteria in §3 to at least two local suppliers; ask for unit price, warranty, local service and spare parts, delivery time, ZPL support confirmation, Android security-patch period for the handhelds, supply of consumables locally, and the return policy for test units; compare in one sheet; the product owner approves the cap and the supplier in writing; then order. Validation per §6 starts when the devices arrive.

## 8. Device management (MDM): requirements and options to evaluate (decision P-4)

**Decision (2026-12-12):** vendor selection and procurement are **deferred**. This section lists what to evaluate so the choice can be made quickly later; the evaluation is done **before final pilot acceptance**. Until then the compensating controls in doc 11 §4.5 apply and the pilot stays on the test set.

**Requirements to evaluate**

| Area | Requirement |
|---|---|
| Security | Remote lock and wipe; enforce screen lock, device encryption, minimum OS and patch level; detect rooted or non-compliant devices |
| App distribution | Private distribution of signed builds, staged rollout, forced update (matches the minimum-version rule, doc 11 §3) |
| Kiosk | Single-app or locked-down mode for stations and shared handhelds |
| Enrollment | Fast, repeatable enrollment (QR or zero-touch) for rugged Android; ownership model (company-owned devices) |
| Operations | Device inventory, last-seen, battery and OS reports; admin roles and audit of admin actions |
| Compatibility | Works with the chosen rugged handhelds and tablets; supports Android Enterprise |
| Offline and sync | Policies apply after reconnect; no effect on the app's offline queue |
| Cost and support | Cost per device per month, minimum contract, local support, exit and data export |

**Options to evaluate (categories; nothing is selected)**

1. **Reuse an MDM or endpoint-management service the company already licenses.** Ask IT first (for example whether the Microsoft 365 licensing the company holds already includes device management); reuse is usually cheapest and quickest.
2. **Android Enterprise with managed Google Play and a low-cost EMM console.** Good fit for company-owned Android fleets; check kiosk and rugged-device support.
3. **The rugged-device vendor's own staging and management tools** for enrollment and configuration, combined with option 1 or 2 for policy.
4. **A specialist rugged-device MDM** for larger fleets; likely more than the pilot needs.
5. **No MDM, documented manual process** (device register, manual app installs, profile deactivation on loss). Acceptable **only for the test set**.

**Evaluation steps:** write the requirement checklist with IT and security; shortlist two or three options from the list above; trial them on the test devices; score against the checklist and cost; record the decision (or the decision to stay manual for a defined scope) in an ADR; plan rollout. No vendor is chosen or bought in this change.
