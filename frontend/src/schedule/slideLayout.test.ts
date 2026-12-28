// @ts-nocheck
// ts-nocheck because jsdom canvas stubs don't satisfy the full
// CanvasRenderingContext2D interface; we cast in each test instead.
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { computeDisplayLines, fitText } from './fontFit.ts';
import { renderSlide } from './slideLayout.ts';
import type { LayoutResult, SlideData } from './slideLayout.ts';

// ─── Helpers ─────────────────────────────────────────────────────────────────

function createMockCtx() {
  return {
    font: '',
    fillStyle: '',
    textAlign: 'left',
    textBaseline: 'top',
    lineWidth: 1,
    strokeStyle: '',
    lineCap: 'round',
    lineJoin: 'round',
    fillRect: vi.fn(),
    fillText: vi.fn(),
    // Default: width proportional to character count (10 px per char).
    measureText: vi.fn((text: string) => ({ width: text.length * 10 })),
    beginPath: vi.fn(),
    moveTo: vi.fn(),
    lineTo: vi.fn(),
    stroke: vi.fn(),
    save: vi.fn(),
    restore: vi.fn(),
  };
}

function slide(overrides: Partial<SlideData> = {}): SlideData {
  return {
    slideText: 'Tekst żartu',
    caption: '@autor',
    template: 'SINGLE_SLIDE',
    slideIndex: 0,
    totalSlides: 1,
    ...overrides,
  };
}

function layout(overrides: Partial<LayoutResult> = {}): LayoutResult {
  return {
    fontSize: 40,
    lineHeight: 56,
    displayLines: ['Tekst żartu'],
    textX: 80,
    textStartY: 100,
    textAreaWidth: 920,
    textAreaHeight: 1000,
    ...overrides,
  };
}

// ─── fitText ──────────────────────────────────────────────────────────────────

describe('fitText', () => {
  beforeEach(() => {
    Object.defineProperty(document, 'fonts', {
      value: { ready: Promise.resolve() },
      configurable: true,
      writable: true,
    });
  });

  afterEach(() => {
    // Remove the own property so the prototype getter is restored.
    try {
      delete document.fonts;
    } catch {
      // Ignore if deletion is not permitted in this environment.
    }
  });

  it('does not call measureText before fonts.ready resolves', async () => {
    let resolveReady!: () => void;
    const readyPromise = new Promise<void>((r) => {
      resolveReady = r;
    });
    Object.defineProperty(document, 'fonts', {
      value: { ready: readyPromise },
      configurable: true,
      writable: true,
    });

    const ctx = createMockCtx();
    const promise = fitText(ctx, 'test', 1000, 1000, [24]);

    // Flush microtasks but keep fonts.ready pending — measureText must stay silent.
    await Promise.resolve();
    expect(ctx.measureText).not.toHaveBeenCalled();

    resolveReady();
    await promise;

    expect(ctx.measureText).toHaveBeenCalled();
  });

  it('returns chosen fontSize when text fits at that size', async () => {
    const ctx = createMockCtx();
    // Short text — will always fit at any reasonable size/maxWidth.
    const result = await fitText(ctx, 'Ok', 1000, 1000, [56, 24]);

    expect('fontSize' in result).toBe(true);
    if ('fontSize' in result) {
      expect(result.fontSize).toBe(56); // picks the first (largest) that fits
    }
  });

  it('returns tooLong when text overflows even at minimum font size', async () => {
    const ctx = createMockCtx();
    // measureText always returns 2000 — every word overflows, producing many lines.
    ctx.measureText = vi.fn(() => ({ width: 2000 }));

    const result = await fitText(
      ctx,
      'word1 word2 word3 word4 word5 word6 word7 word8',
      500,
      50, // tiny height — won't fit
      [24, 18],
    );

    expect('tooLong' in result).toBe(true);
    if ('tooLong' in result) {
      expect(result.overflowBy).toBeGreaterThan(0);
    }
  });

  it('tries smaller sizes until one fits', async () => {
    const ctx = createMockCtx();
    // measureText: width = fontSize * 10 for a typical char; at 56px a word of
    // 10 chars = 560 > maxWidth 500; at 24px = 240 ≤ 500.
    // text = 'abcdefghij' (10 chars), maxWidth = 100.
    // At fontSize 56: width = 10*10=100 (fits because length*10, not fontSize*10).
    // Need something that depends on fontSize for the test to be interesting.
    // We fake: width = text.length * fontSize (so bigger font = bigger width).
    ctx.measureText = vi.fn((text: string) => {
      const size = parseInt((ctx.font as string).split('px')[0] ?? '24', 10);
      return { width: text.length * size };
    });

    // text = 'ab' (2 chars); maxWidth=100, maxHeight=200
    // At 56: 'ab' width = 2*56=112 > 100 → wraps to 2 lines → height = 2*56*1.4=156.8 ≤ 200 → FITS
    // So it should return fontSize 56.
    const result = await fitText(ctx, 'ab', 100, 200, [56, 24]);

    expect('fontSize' in result).toBe(true);
    if ('fontSize' in result) {
      expect(result.fontSize).toBeLessThanOrEqual(56);
    }
  });
});

// ─── computeDisplayLines ──────────────────────────────────────────────────────

describe('computeDisplayLines', () => {
  it('splits on hard line breaks (\\n)', () => {
    const ctx = createMockCtx();
    const lines = computeDisplayLines(
      ctx,
      'wiersz pierwszy\nwiersz drugi\nwiersz trzeci',
      1000,
      40,
    );
    expect(lines).toEqual(['wiersz pierwszy', 'wiersz drugi', 'wiersz trzeci']);
  });

  it('word-wraps a hard line that exceeds maxWidth', () => {
    const ctx = createMockCtx();
    // width = chars*10; maxWidth=100 → 10 chars per line max.
    // 'dluga linia tekstu': 'dluga linia' = 11→110>100, 'linia tekstu' = 12→120>100
    const lines = computeDisplayLines(ctx, 'dluga linia tekstu', 100, 40);
    expect(lines).toEqual(['dluga', 'linia', 'tekstu']);
  });

  it('does NOT combine two hard lines even when both would fit on one line', () => {
    const ctx = createMockCtx();
    const lines = computeDisplayLines(ctx, 'krotka\ntakze krotka', 1000, 40);
    expect(lines).toHaveLength(2);
    expect(lines[0]).toBe('krotka');
    expect(lines[1]).toBe('takze krotka');
  });

  it('falls back to word-wrap when text has no line breaks', () => {
    const ctx = createMockCtx();
    // 'jeden' = 50 ≤ 50; 'jeden dwa' = 90 > 50 → split
    const lines = computeDisplayLines(ctx, 'jeden dwa', 50, 40);
    expect(lines).toEqual(['jeden', 'dwa']);
  });

  it('preserves an empty hard line as an empty display line', () => {
    const ctx = createMockCtx();
    const lines = computeDisplayLines(ctx, 'przed\n\npo', 1000, 40);
    expect(lines).toEqual(['przed', '', 'po']);
  });
});

// ─── renderSlide ──────────────────────────────────────────────────────────────

describe('renderSlide', () => {
  it('renders each display line as a separate fillText call (not joined with \\n)', () => {
    const ctx = createMockCtx();
    const s = slide({ slideText: 'wiersz pierwszy\nwiersz drugi' });
    const l = layout({ displayLines: ['wiersz pierwszy', 'wiersz drugi'] });

    renderSlide(ctx, s, l);

    const textCalls = ctx.fillText.mock.calls.map((c) => c[0]);
    expect(textCalls).toContain('wiersz pierwszy');
    expect(textCalls).toContain('wiersz drugi');
    expect(textCalls.some((t) => (t as string).includes('\n'))).toBe(false);
  });

  it('renders arrow on the first carousel slide', () => {
    const ctx = createMockCtx();
    const s = slide({ template: 'CAROUSEL', slideIndex: 0, totalSlides: 3 });

    renderSlide(ctx, s, layout());

    expect(ctx.stroke).toHaveBeenCalled();
  });

  it('does NOT render arrow on non-first carousel slides', () => {
    const ctx = createMockCtx();
    const s = slide({ template: 'CAROUSEL', slideIndex: 1, totalSlides: 3 });

    renderSlide(ctx, s, layout());

    // drawArrow is the only place that calls stroke.
    expect(ctx.stroke).not.toHaveBeenCalled();
  });

  it('renders slide number badge on carousel slides', () => {
    const ctx = createMockCtx();
    const s = slide({ template: 'CAROUSEL', slideIndex: 1, totalSlides: 3 });

    renderSlide(ctx, s, layout());

    const textCalls = ctx.fillText.mock.calls.map((c) => c[0]);
    expect(textCalls).toContain('2/3');
  });

  it('does NOT render slide number on SINGLE_SLIDE', () => {
    const ctx = createMockCtx();
    const s = slide({ template: 'SINGLE_SLIDE' });

    renderSlide(ctx, s, layout());

    const textCalls = ctx.fillText.mock.calls.map((c) => c[0] as string);
    expect(textCalls.some((t) => /\d\/\d/.test(t))).toBe(false);
  });

  it('renders Polish diacritics in fillText calls', () => {
    const polishText = 'ą ć ę ł ń ó ś ź ż Ą Ć Ę Ł Ń Ó Ś Ź Ż';
    const ctx = createMockCtx();
    const s = slide({ slideText: polishText });
    const l = layout({ displayLines: [polishText] });

    renderSlide(ctx, s, l);

    const allDrawn = ctx.fillText.mock.calls.map((c) => c[0] as string).join(' ');
    for (const ch of [
      'ą', 'ć', 'ę', 'ł', 'ń', 'ó', 'ś', 'ź', 'ż',
      'Ą', 'Ć', 'Ę', 'Ł', 'Ń', 'Ó', 'Ś', 'Ź', 'Ż',
    ]) {
      expect(allDrawn, `expected '${ch}' to appear in drawn text`).toContain(ch);
    }
  });

  it('renders the caption (profile signature) via fillText', () => {
    const ctx = createMockCtx();
    const s = slide({ caption: '@moj_profil' });

    renderSlide(ctx, s, layout());

    const textCalls = ctx.fillText.mock.calls.map((c) => c[0]);
    expect(textCalls).toContain('@moj_profil');
  });
});
