import { computeDisplayLines, FONT_FAMILY, LINE_HEIGHT_RATIO } from './fontFit.ts';

export type SlideTemplate = 'SINGLE_SLIDE' | 'CAROUSEL';

export interface SlideData {
  slideText: string;
  caption: string;
  template: SlideTemplate;
  slideIndex: number;
  totalSlides: number;
}

export interface LayoutResult {
  fontSize: number;
  lineHeight: number;
  displayLines: string[];
  textX: number;
  textStartY: number;
  textAreaWidth: number;
  textAreaHeight: number;
}

export const CANVAS_W = 1080;
export const CANVAS_H = 1350;

const PAD_X = 80;
const PAD_TOP = 100;
const PAD_BOTTOM = 80;
const CAROUSEL_HEADER_H = 80;
const SIGNATURE_H = 60;

// Default body font sizes (decreasing order, largest first).
export const FONT_SIZES_BODY = [56, 48, 40, 32, 24, 18];
// Last CAROUSEL slide uses a larger starting size to visually emphasise the punchline.
export const FONT_SIZES_PUNCHLINE = [72, 60, 48, 40, 32, 24, 18];

type MeasurableCtx = Pick<CanvasRenderingContext2D, 'measureText' | 'font'>;

export function getTextArea(slide: SlideData): {
  x: number;
  y: number;
  width: number;
  height: number;
} {
  const headerH = slide.template === 'CAROUSEL' ? CAROUSEL_HEADER_H : 0;
  return {
    x: PAD_X,
    y: PAD_TOP + headerH,
    width: CANVAS_W - 2 * PAD_X,
    height: CANVAS_H - PAD_TOP - headerH - SIGNATURE_H - PAD_BOTTOM,
  };
}

// Builds a LayoutResult for the given fontSize.  Called after fitText resolves
// to combine the chosen font size with slide geometry into a renderable shape.
export function buildLayoutResult(
  ctx: MeasurableCtx,
  slide: SlideData,
  fontSize: number,
): LayoutResult {
  const area = getTextArea(slide);
  const displayLines = computeDisplayLines(ctx, slide.slideText, area.width, fontSize);
  return {
    fontSize,
    lineHeight: fontSize * LINE_HEIGHT_RATIO,
    displayLines,
    textX: area.x,
    textStartY: area.y,
    textAreaWidth: area.width,
    textAreaHeight: area.height,
  };
}

// Pure render function — no React, no async.  Called identically from the
// live preview component and (in T-143) from the PNG export path.
export function renderSlide(
  ctx: CanvasRenderingContext2D,
  slide: SlideData,
  layout: LayoutResult,
): void {
  const { fontSize, lineHeight, displayLines, textX, textStartY } = layout;

  // Background
  ctx.fillStyle = '#ffffff';
  ctx.fillRect(0, 0, CANVAS_W, CANVAS_H);

  // Carousel header: slide number + right-pointing arrow on the first slide only.
  if (slide.template === 'CAROUSEL') {
    const numFontSize = 28;
    const numY = PAD_TOP + CAROUSEL_HEADER_H / 2;
    ctx.font = `600 ${numFontSize}px ${FONT_FAMILY}`;
    ctx.fillStyle = '#6b6661';
    ctx.textAlign = 'left';
    ctx.textBaseline = 'middle';
    ctx.fillText(`${slide.slideIndex + 1}/${slide.totalSlides}`, textX, numY);

    if (slide.slideIndex === 0) {
      drawArrow(ctx, CANVAS_W - PAD_X - 40, numY);
    }
  }

  // Main text — left-aligned, top-baseline, one fillText call per display line.
  ctx.font = `${fontSize}px ${FONT_FAMILY}`;
  ctx.fillStyle = '#1c1917';
  ctx.textAlign = 'left';
  ctx.textBaseline = 'top';
  let y = textStartY;
  for (const line of displayLines) {
    ctx.fillText(line, textX, y);
    y += lineHeight;
  }

  // Profile signature at bottom.
  const sigFontSize = 28;
  const sigY = CANVAS_H - PAD_BOTTOM - SIGNATURE_H / 2;
  ctx.font = `500 ${sigFontSize}px ${FONT_FAMILY}`;
  ctx.fillStyle = '#6b6661';
  ctx.textAlign = 'left';
  ctx.textBaseline = 'middle';
  ctx.fillText(slide.caption, textX, sigY);
}

function drawArrow(ctx: CanvasRenderingContext2D, x: number, y: number): void {
  const size = 32;
  ctx.save();
  ctx.strokeStyle = '#1c1917';
  ctx.lineWidth = 3;
  ctx.lineCap = 'round';
  ctx.lineJoin = 'round';
  ctx.beginPath();
  ctx.moveTo(x - size / 2, y);
  ctx.lineTo(x + size / 2, y);
  ctx.moveTo(x + size / 4, y - size / 3);
  ctx.lineTo(x + size / 2, y);
  ctx.lineTo(x + size / 4, y + size / 3);
  ctx.stroke();
  ctx.restore();
}
