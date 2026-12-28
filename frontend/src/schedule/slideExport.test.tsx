// @ts-nocheck — jsdom canvas stubs don't satisfy CanvasRenderingContext2D
import { beforeEach, afterEach, describe, expect, it, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import { generateSlideFilenames } from './slideExport.ts';
import ExportPanel from './ExportPanel.tsx';
import type { SlideData } from './slideLayout.ts';

// ─── Helpers ─────────────────────────────────────────────────────────────────

function makeSlides(count: number): SlideData[] {
  return Array.from({ length: count }, (_, i) => ({
    slideText: 'Tekst żartu',
    caption: '@autor',
    template: 'CAROUSEL' as const,
    slideIndex: i,
    totalSlides: count,
  }));
}

// ─── generateSlideFilenames ───────────────────────────────────────────────────

describe('generateSlideFilenames', () => {
  it('generates the correct number of filenames for a carousel', () => {
    const names = generateSlideFilenames(42, 3);
    expect(names).toHaveLength(3);
  });

  it('generates filenames in ascending slide order', () => {
    const names = generateSlideFilenames(7, 4);
    expect(names[0]).toBe('draft-7-01.png');
    expect(names[1]).toBe('draft-7-02.png');
    expect(names[2]).toBe('draft-7-03.png');
    expect(names[3]).toBe('draft-7-04.png');
  });

  it('single slide produces one filename', () => {
    const names = generateSlideFilenames(1, 1);
    expect(names).toHaveLength(1);
    expect(names[0]).toBe('draft-1-01.png');
  });

  it('filenames do not contain joke content — only draft id and slide number', () => {
    const names = generateSlideFilenames(99, 5);
    const pattern = /^draft-\d+-\d{2}\.png$/;
    for (const name of names) {
      expect(name).toMatch(pattern);
    }
  });
});

// ─── ExportPanel — share fallback ────────────────────────────────────────────

describe('ExportPanel — when navigator.share is unavailable', () => {
  beforeEach(() => {
    // jsdom has no navigator.share; this explicitly ensures the state is clean.
    Object.defineProperty(navigator, 'share', {
      value: undefined,
      configurable: true,
      writable: true,
    });
    Object.defineProperty(navigator, 'canShare', {
      value: undefined,
      configurable: true,
      writable: true,
    });
  });

  afterEach(() => {
    try {
      delete navigator.share;
      delete navigator.canShare;
    } catch {
      // ignore
    }
  });

  it('shows only the download button — no share button, no errors thrown', () => {
    expect(() =>
      render(
        <ExportPanel slides={makeSlides(1)} draftId={1} isValid={true} />,
      ),
    ).not.toThrow();

    expect(screen.getByRole('button', { name: 'Pobierz' })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Udostępnij' })).not.toBeInTheDocument();
  });
});

// ─── ExportPanel — validity gate from T-142 ──────────────────────────────────

describe('ExportPanel — validity gate', () => {
  it('disables export button when isValid is false (tooLong reported by SlidePreview)', () => {
    render(
      <ExportPanel slides={makeSlides(1)} draftId={5} isValid={false} />,
    );
    expect(screen.getByRole('button', { name: 'Pobierz' })).toBeDisabled();
  });

  it('enables export button when isValid is true', () => {
    render(
      <ExportPanel slides={makeSlides(1)} draftId={5} isValid={true} />,
    );
    expect(screen.getByRole('button', { name: 'Pobierz' })).not.toBeDisabled();
  });
});
