# Cycle 2C Board OCR Cross-Domain Evaluation Report

- **Model asset**: `app/src/main/assets/board_ocr.xqocr` (110,908 bytes = 108.3 KB, per-channel INT8)
- **Locator algorithm**: Color-agnostic Thin-Ridge (d=2,3) + O(H) Chu River 7-col discontinuity + Upper/Lower Palace X-diagonals + Outer Border Lock

## 1. Held-out Multi-Skin Synthetic Full-Board E2E (Clean + Dirty Phone + WeChat Bubbles + 180° Flipped)
- Boards located: **36/36** (100.0%)
- Exact 90/90 board match: **36/36** (100.0%)
- Cell accuracy (all 90 squares): **100.00%** (3240/3240)
- Non-empty piece accuracy: **100.00%** (931/931)
- 180° Black-at-bottom orientation accuracy: **100.0%** (36/36)
- Honest amber gating: 3/3240 cells flagged uncertain; caught **0/0** (100.0%) errors
- Host Python locator median time: 718.3 ms

## 2. Real Cross-Domain Screenshots (RedMagic NX809J — Walnut / Paper / InkJade / Puzzle / Spar + Unseen Video Skin)
- Boards located: **9/9** (100.0%)
- Valid 1R+1B King structural pass (note: `17_spar_puzzle_consolidate.png` has top 2 rows clipped off-screen in source image): **8/9** (8/8 on full-board screenshots)

| Screenshot | Located | Pieces | Uncertain | Valid Kings | Recognized Board FEN |
|---|---|---|---|---|---|
| `04_fsrs_drill.png` | YES | 32 | 0 | YES | `rnbakabr1/9/1c4nc1/p1p1p1p1p/9/9/P1P1P1P1P/1C2C1N2/9/RNBAKAB1R` |
| `05_opening_tree.png` | YES | 32 | 0 | YES | `rnbakabnr/9/1c5c1/p1p1p1p1p/9/9/P1P1P1P1P/1C5C1/9/RNBAKABNR` |
| `08_trap_detail.png` | YES | 25 | 0 | YES | `2ba1k1R1/4a4/2c1b3r/pr6p/2p1C1P2/9/P1n1P3P/2N3C2/9/2BAKAB2` |
| `14_spar_clock_play.png` | YES | 32 | 0 | YES | `rnbakabnr/9/1c5c1/p1p1p1p1p/9/9/P1P1P1P1P/1C5C1/9/RNBAKABNR` |
| `15_spar_blunder_guard.png` | YES | 31 | 0 | YES | `rnbakab1r/9/1c4nc1/p1p1C1p1p/9/9/P1P1P1P1P/1C7/9/RNBAKABNR` |
| `16_spar_puzzle.png` | YES | 15 | 0 | YES | `3k5/2P1P4/9/9/5c3/4P1P2/9/4BK3/2R1n4/3AnABc1` |
| `17_spar_puzzle_consolidate.png` (top 2 rows clipped) | YES | 12 | 4 | NO | `9/9/9/9/5c3/4P1P2/9/4BK3/2R1n4/3AnABc1` |
| `24_themes_paper.png` | YES | 32 | 0 | YES | `rnbakabnr/9/1c5c1/p1p1p1p1p/9/9/P1P1P1P1P/1C5C1/9/RNBAKABNR` |
| `25_themes_jade.png` | YES | 32 | 0 | YES | `rnbakabnr/9/1c5c1/p1p1p1p1p/9/9/P1P1P1P1P/1C5C1/9/RNBAKABNR` |
| `09_study_video.png (Huang Danqing video player crop)` | YES | 32 | 2 | YES | `rnbakabnr/9/1c5c1/p1p1p1p1p/9/9/P1P1P1P1P/1C5C1/9/RNBAKABNR` |

## 3. Non-Board Negative Rejection (Real App UI + Synthetic Tables/Chats/Noise)
- Negatives tested: **21**
- False positives: **0/21** (0.0%)
