/**
 * T-099: Verifies that the all-candidates list does not cause horizontal
 * overflow at typical mobile viewport widths.
 *
 * Uses page.setContent() with inlined CSS so no backend is required — this is
 * a pure CSS/layout test, not an integration test.
 */
import { expect, test } from "@playwright/test";
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));
const src = join(__dirname, "../src");

const tokensCss = readFileSync(join(src, "styles/tokens.css"), "utf-8");
// Strip @import so it doesn't attempt a relative fetch from about:blank
const indexCss = readFileSync(join(src, "index.css"), "utf-8").replace(
  /@import[^;]+;/g,
  "",
);
const appCss = readFileSync(join(src, "App.css"), "utf-8");

function buildCandidates(count: number): string {
  return Array.from(
    { length: count },
    (_, i) => `
      <li class="all-candidates-item">
        <span class="all-candidates-text">HIPERKONKRETNieZłamaćBezSpacjiDługaFraza${i}</span>
        <span class="all-candidates-mechanism">MechanizmHiperKonkretnyBezSpacji${i}</span>
        ${
          i % 2 === 0
            ? '<span class="all-candidates-accepted">Zaakceptowana</span>'
            : '<span class="all-candidates-rejected">Odrzucona: ZbytNiskaOcenaAIPonitejProgu</span>'
        }
      </li>`,
  ).join("\n");
}

for (const width of [320, 375, 430]) {
  test(`scrollWidth <= clientWidth at ${width}px with 38 candidates`, async ({
    page,
  }) => {
    await page.setViewportSize({ width, height: 844 });

    await page.setContent(`<!DOCTYPE html>
<html>
<head>
  <meta name="viewport" content="width=device-width, initial-scale=1">
</head>
<body>
  <div class="app">
    <div class="ai-proposals">
      <div class="all-candidates">
        <ul class="all-candidates-list">
          ${buildCandidates(38)}
        </ul>
      </div>
    </div>
  </div>
</body>
</html>`);

    await page.addStyleTag({ content: tokensCss });
    await page.addStyleTag({ content: indexCss });
    await page.addStyleTag({ content: appCss });

    const { scrollWidth, clientWidth } = await page.evaluate(() => ({
      scrollWidth: document.documentElement.scrollWidth,
      clientWidth: document.documentElement.clientWidth,
    }));

    expect(scrollWidth).toBeLessThanOrEqual(clientWidth);
  });
}

/**
 * T-125: version history list must not overflow horizontally either, even
 * with a long, unbroken reason/content string and no spaces to wrap on.
 */
function buildVersionHistoryItems(count: number): string {
  return Array.from(
    { length: count },
    (_, i) => `
      <li class="version-history-item">
        <div class="version-history-item-meta">
          <span class="version-history-item-date">23 gru 2026, 10:0${i}</span>
          <span class="version-history-item-reason">PrzedWyboremPuentyBezSpacjiDlugiPowod${i}</span>
        </div>
        <p class="version-history-item-content">BardzoDlugaPuentaBezZadnychSpacjiKtoraMoglabyCosZlamacNaMalymEkranieTelefonu${i}</p>
        <button type="button" class="version-history-restore-btn">Przywróć</button>
      </li>`,
  ).join("\n");
}

for (const width of [320, 375, 430]) {
  test(`version history scrollWidth <= clientWidth at ${width}px with 12 entries`, async ({
    page,
  }) => {
    await page.setViewportSize({ width, height: 844 });

    await page.setContent(`<!DOCTYPE html>
<html>
<head>
  <meta name="viewport" content="width=device-width, initial-scale=1">
</head>
<body>
  <div class="app">
    <section class="version-history" aria-label="Historia wersji">
      <div class="version-history-body">
        <ul class="version-history-list">
          ${buildVersionHistoryItems(12)}
        </ul>
      </div>
    </section>
  </div>
</body>
</html>`);

    await page.addStyleTag({ content: tokensCss });
    await page.addStyleTag({ content: indexCss });
    await page.addStyleTag({ content: appCss });

    const { scrollWidth, clientWidth } = await page.evaluate(() => ({
      scrollWidth: document.documentElement.scrollWidth,
      clientWidth: document.documentElement.clientWidth,
    }));

    expect(scrollWidth).toBeLessThanOrEqual(clientWidth);
  });
}

/**
 * T-142: Slide preview (canvas) must not cause horizontal overflow on mobile.
 * Tests both SINGLE_SLIDE and CAROUSEL templates.
 */
function buildSlidePreviewHtml(template: "SINGLE_SLIDE" | "CAROUSEL"): string {
  const isCarousel = template === "CAROUSEL";
  return `<!DOCTYPE html>
<html>
<head>
  <meta name="viewport" content="width=device-width, initial-scale=1">
</head>
<body>
  <div class="app" style="padding: 0 20px;">
    <div class="slide-preview">
      <canvas class="slide-preview-canvas" width="1080" height="1350"></canvas>
      ${isCarousel ? '<p class="slide-preview-overflow">Skróć tekst o około 42 znaków — bardzo długa wiadomość bez możliwości zawijania BardzoLongWordThatCouldOverflow</p>' : ""}
    </div>
  </div>
</body>
</html>`;
}

test("slide preview SINGLE_SLIDE scrollWidth <= clientWidth at 360px", async ({
  page,
}) => {
  await page.setViewportSize({ width: 360, height: 844 });
  await page.setContent(buildSlidePreviewHtml("SINGLE_SLIDE"));
  await page.addStyleTag({ content: tokensCss });
  await page.addStyleTag({ content: indexCss });
  await page.addStyleTag({ content: appCss });

  const { scrollWidth, clientWidth } = await page.evaluate(() => ({
    scrollWidth: document.documentElement.scrollWidth,
    clientWidth: document.documentElement.clientWidth,
  }));

  expect(scrollWidth).toBeLessThanOrEqual(clientWidth);
});

test("slide preview CAROUSEL (with overflow message) scrollWidth <= clientWidth at 360px", async ({
  page,
}) => {
  await page.setViewportSize({ width: 360, height: 844 });
  await page.setContent(buildSlidePreviewHtml("CAROUSEL"));
  await page.addStyleTag({ content: tokensCss });
  await page.addStyleTag({ content: indexCss });
  await page.addStyleTag({ content: appCss });

  const { scrollWidth, clientWidth } = await page.evaluate(() => ({
    scrollWidth: document.documentElement.scrollWidth,
    clientWidth: document.documentElement.clientWidth,
  }));

  expect(scrollWidth).toBeLessThanOrEqual(clientWidth);
});

/**
 * T-143: Export panel (download + share buttons) must not cause horizontal
 * overflow on mobile. Tests with both buttons visible (worst-case layout).
 */
test("export panel scrollWidth <= clientWidth at 360px", async ({ page }) => {
  await page.setViewportSize({ width: 360, height: 844 });

  await page.setContent(`<!DOCTYPE html>
<html>
<head>
  <meta name="viewport" content="width=device-width, initial-scale=1">
</head>
<body>
  <div class="app" style="padding: 0 20px;">
    <div class="export-panel">
      <button type="button" class="export-panel-btn">Pobierz</button>
      <button type="button" class="export-panel-btn export-panel-btn--share">Udostępnij</button>
    </div>
  </div>
</body>
</html>`);

  await page.addStyleTag({ content: tokensCss });
  await page.addStyleTag({ content: indexCss });
  await page.addStyleTag({ content: appCss });

  const { scrollWidth, clientWidth } = await page.evaluate(() => ({
    scrollWidth: document.documentElement.scrollWidth,
    clientWidth: document.documentElement.clientWidth,
  }));

  expect(scrollWidth).toBeLessThanOrEqual(clientWidth);
});
