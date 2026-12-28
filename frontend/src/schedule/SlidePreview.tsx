import { useEffect, useRef, useState } from 'react';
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

interface SlidePreviewProps {
  slide: SlideData;
  // Called whenever the layout validity changes.  Parent wires this to the
  // export button (T-143) so it can be disabled while text is too long.
  onValidityChange?: (valid: boolean) => void;
}

export type { SlideData };

export default function SlidePreview({ slide, onValidityChange }: SlidePreviewProps) {
  const canvasRef = useRef<HTMLCanvasElement>(null);
  const [overflowMessage, setOverflowMessage] = useState<string | null>(null);

  // Keep the latest callback without it being an effect dependency.
  const onValidityChangeRef = useRef(onValidityChange);
  useEffect(() => {
    onValidityChangeRef.current = onValidityChange;
  }, [onValidityChange]);

  useEffect(() => {
    const canvas = canvasRef.current;
    if (!canvas) return;
    const ctx = canvas.getContext('2d');
    if (!ctx) return;

    let cancelled = false;

    const isLastCarousel =
      slide.template === 'CAROUSEL' && slide.slideIndex === slide.totalSlides - 1;
    const fontSizes = isLastCarousel ? FONT_SIZES_PUNCHLINE : FONT_SIZES_BODY;
    const area = getTextArea(slide);

    fitText(ctx, slide.slideText, area.width, area.height, fontSizes).then((fitResult) => {
      if (cancelled) return;

      if ('tooLong' in fitResult) {
        setOverflowMessage(`Skróć tekst o około ${fitResult.overflowBy} znaków`);
        onValidityChangeRef.current?.(false);
        // Still render with the minimum font size for visual feedback.
        const layout = buildLayoutResult(ctx, slide, fontSizes[fontSizes.length - 1]);
        renderSlide(ctx, slide, layout);
      } else {
        setOverflowMessage(null);
        onValidityChangeRef.current?.(true);
        const layout = buildLayoutResult(ctx, slide, fitResult.fontSize);
        renderSlide(ctx, slide, layout);
      }
    });

    return () => {
      cancelled = true;
    };
  }, [slide]);

  const slideLabel =
    slide.totalSlides > 1
      ? `Podgląd planszy ${slide.slideIndex + 1} z ${slide.totalSlides}`
      : 'Podgląd planszy';

  return (
    <div className="slide-preview">
      {/* canvas width/height attributes set resolution; CSS scales for display */}
      <canvas
        ref={canvasRef}
        width={CANVAS_W}
        height={CANVAS_H}
        className="slide-preview-canvas"
        aria-label={slideLabel}
      />
      {overflowMessage !== null && (
        <p className="slide-preview-overflow" role="alert">
          {overflowMessage}
        </p>
      )}
    </div>
  );
}
