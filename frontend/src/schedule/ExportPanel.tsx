import { useState } from 'react';
import { generateSlideBlob, generateSlideFilenames, downloadBlob, canShare, shareFiles } from './slideExport.ts';
import type { SlideData } from './slideLayout.ts';

export interface ExportPanelProps {
  slides: SlideData[];
  draftId: number;
  /** Pass false when SlidePreview reported tooLong via onValidityChange. */
  isValid: boolean;
}

export default function ExportPanel({ slides, draftId, isValid }: ExportPanelProps) {
  const [isExporting, setIsExporting] = useState(false);
  const shareSupported = canShare();

  const disabled = !isValid || isExporting;

  async function handleDownload() {
    if (disabled) return;
    setIsExporting(true);
    try {
      const blobs = await Promise.all(slides.map(generateSlideBlob));
      const filenames = generateSlideFilenames(draftId, slides.length);
      for (let i = 0; i < blobs.length; i++) {
        downloadBlob(blobs[i], filenames[i]);
      }
    } finally {
      setIsExporting(false);
    }
  }

  async function handleShare() {
    if (disabled) return;
    setIsExporting(true);
    try {
      const blobs = await Promise.all(slides.map(generateSlideBlob));
      const filenames = generateSlideFilenames(draftId, slides.length);
      await shareFiles(blobs, filenames);
    } finally {
      setIsExporting(false);
    }
  }

  return (
    <div className="export-panel">
      <button
        type="button"
        className="export-panel-btn"
        disabled={disabled}
        onClick={() => { void handleDownload(); }}
      >
        {isExporting ? 'Eksportowanie…' : 'Pobierz'}
      </button>
      {shareSupported && (
        <button
          type="button"
          className="export-panel-btn export-panel-btn--share"
          disabled={disabled}
          onClick={() => { void handleShare(); }}
        >
          Udostępnij
        </button>
      )}
    </div>
  );
}
