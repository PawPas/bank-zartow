import { fitText } from './fontFit.ts';
import {
  buildLayoutResult,
  renderSlide,
  CANVAS_W,
  CANVAS_H,
  FONT_SIZES_BODY,
  FONT_SIZES_PUNCHLINE,
  getTextArea,
  type SlideData,
} from './slideLayout.ts';

export async function generateSlideBlob(slide: SlideData): Promise<Blob> {
  const canvas = document.createElement('canvas');
  canvas.width = CANVAS_W;
  canvas.height = CANVAS_H;
  const ctx = canvas.getContext('2d');
  if (ctx === null) throw new Error('Canvas 2D context unavailable');

  const isLastCarousel =
    slide.template === 'CAROUSEL' && slide.slideIndex === slide.totalSlides - 1;
  const fontSizes = isLastCarousel ? FONT_SIZES_PUNCHLINE : FONT_SIZES_BODY;
  const area = getTextArea(slide);

  // Always await fonts.ready — this is a fresh offscreen canvas, never assume prior load.
  const fitResult = await fitText(ctx, slide.slideText, area.width, area.height, fontSizes);
  const fontSize =
    'tooLong' in fitResult ? fontSizes[fontSizes.length - 1] : fitResult.fontSize;

  const layout = buildLayoutResult(ctx, slide, fontSize);
  renderSlide(ctx, slide, layout);

  return new Promise<Blob>((resolve, reject) => {
    canvas.toBlob(
      (blob) => {
        if (blob !== null) resolve(blob);
        else reject(new Error('canvas.toBlob returned null'));
      },
      'image/png',
    );
  });
}

export function generateSlideFilenames(draftId: number, slideCount: number): string[] {
  return Array.from({ length: slideCount }, (_, i) => {
    const n = String(i + 1).padStart(2, '0');
    return `draft-${draftId}-${n}.png`;
  });
}

export function downloadBlob(blob: Blob, filename: string): void {
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = filename;
  a.click();
  URL.revokeObjectURL(url);
}

function downloadBlobs(blobs: Blob[], filenames: string[]): void {
  for (let i = 0; i < blobs.length; i++) {
    downloadBlob(blobs[i], filenames[i]);
  }
}

export function canShare(): boolean {
  const nav = navigator as unknown as Record<string, unknown>;
  return typeof nav['share'] === 'function' && typeof nav['canShare'] === 'function';
}

export async function shareFiles(blobs: Blob[], filenames: string[]): Promise<void> {
  const files = blobs.map(
    (blob, i) => new File([blob], filenames[i], { type: 'image/png' }),
  );
  const nav = navigator as unknown as {
    share?: (data?: ShareData) => Promise<void>;
    canShare?: (data?: ShareData) => boolean;
  };
  if (typeof nav.share === 'function' && typeof nav.canShare === 'function' && nav.canShare({ files })) {
    await nav.share({ files });
  } else {
    downloadBlobs(blobs, filenames);
  }
}
