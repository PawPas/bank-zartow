// Shared font family — must match the Inter <link> in index.html.
export const FONT_FAMILY = "Inter, system-ui, -apple-system, 'Segoe UI', sans-serif";
export const LINE_HEIGHT_RATIO = 1.4;

export type FitResult = { fontSize: number } | { tooLong: true; overflowBy: number };

type MeasurableCtx = Pick<CanvasRenderingContext2D, 'measureText' | 'font'>;

// Hard-line semantics: \n creates paragraph breaks, each rendered as a separate
// display line.  If a hard line still exceeds maxWidth it is further broken by
// word-wrap *within that line only*.  A single word wider than maxWidth is
// emitted as-is; font-size reduction (via fitText) handles that case globally.
function wrapHardLine(
  ctx: MeasurableCtx,
  hardLine: string,
  maxWidth: number,
): string[] {
  if (hardLine === '') return [''];
  if (ctx.measureText(hardLine).width <= maxWidth) return [hardLine];

  const words = hardLine.split(' ');
  const result: string[] = [];
  let current = '';

  for (const word of words) {
    const candidate = current === '' ? word : `${current} ${word}`;
    if (ctx.measureText(candidate).width > maxWidth) {
      if (current !== '') {
        result.push(current);
        current = word;
      } else {
        // Single word wider than maxWidth — emit as-is.
        result.push(word);
        current = '';
      }
    } else {
      current = candidate;
    }
  }

  if (current !== '') result.push(current);
  return result;
}

// Sets ctx.font for the given fontSize, then computes all display lines.
// Exported so callers can re-use the result without re-running fitText.
export function computeDisplayLines(
  ctx: MeasurableCtx,
  text: string,
  maxWidth: number,
  fontSize: number,
): string[] {
  ctx.font = `${fontSize}px ${FONT_FAMILY}`;
  const result: string[] = [];
  for (const line of text.split('\n')) {
    result.push(...wrapHardLine(ctx, line, maxWidth));
  }
  return result.length > 0 ? result : [''];
}

// Waits for document.fonts.ready before measuring — required so the browser
// uses the loaded Inter typeface instead of a system-font fallback for metrics.
export async function fitText(
  ctx: MeasurableCtx,
  text: string,
  maxWidth: number,
  maxHeight: number,
  fontSizes: number[],
): Promise<FitResult> {
  if (fontSizes.length === 0) return { tooLong: true, overflowBy: 1 };

  await document.fonts.ready;

  for (const fontSize of fontSizes) {
    const lines = computeDisplayLines(ctx, text, maxWidth, fontSize);
    const totalHeight = lines.length * fontSize * LINE_HEIGHT_RATIO;
    if (totalHeight <= maxHeight) return { fontSize };
  }

  // All sizes failed — report overflow for the smallest font size.
  const minFontSize = fontSizes[fontSizes.length - 1];
  const lines = computeDisplayLines(ctx, text, maxWidth, minFontSize);
  const lineHeight = minFontSize * LINE_HEIGHT_RATIO;
  const totalHeight = lines.length * lineHeight;
  const overflowHeight = totalHeight - maxHeight;
  const avgCharWidth = Math.max(1, ctx.measureText('x').width);
  const avgCharsPerLine = Math.max(1, Math.floor(maxWidth / avgCharWidth));
  const overflowLines = overflowHeight / lineHeight;
  const overflowBy = Math.max(1, Math.ceil(overflowLines * avgCharsPerLine));

  return { tooLong: true, overflowBy };
}
