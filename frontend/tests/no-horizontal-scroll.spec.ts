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
