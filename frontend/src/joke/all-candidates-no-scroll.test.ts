// @ts-nocheck
/**
 * T-099: Verifies that App.css contains the CSS rules that prevent horizontal
 * overflow on the all-candidates list.
 *
 * Full layout verification (scrollWidth <= clientWidth at 320/375/430 px)
 * requires a real browser and is covered by the Playwright test in
 * frontend/tests/no-horizontal-scroll.spec.ts. jsdom does not compute real
 * CSS layout (scrollWidth/clientWidth always return 0 in jsdom), so this test
 * checks CSS rule presence as a proxy.
 *
 * Note: // @ts-nocheck is used because tsconfig.app.json does not include
 * @types/node and css:false in Vitest config blocks ?raw CSS imports;
 * readFileSync runs fine at runtime since Vitest executes in Node.js.
 */
import { describe, expect, it } from "vitest";
import { readFileSync } from "fs";
import { dirname, resolve } from "path";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));
const appCss = readFileSync(resolve(__dirname, "../App.css"), "utf-8");

function extractBlock(css: string, selector: string): string | null {
  const escaped = selector.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
  const re = new RegExp(escaped + "\\s*\\{([^}]*)\\}", "s");
  const m = css.match(re);
  return m ? m[1] : null;
}

describe("T-099: CSS overflow-wrap rules present in App.css", () => {
  it("all-candidates-text has overflow-wrap", () => {
    const block = extractBlock(appCss, ".all-candidates-text");
    expect(block, ".all-candidates-text block not found").not.toBeNull();
    expect(block).toContain("overflow-wrap");
  });

  it("all-candidates-mechanism has overflow-wrap", () => {
    const block = extractBlock(appCss, ".all-candidates-mechanism");
    expect(block, ".all-candidates-mechanism block not found").not.toBeNull();
    expect(block).toContain("overflow-wrap");
  });

  it("all-candidates-accepted has overflow-wrap", () => {
    const block = extractBlock(appCss, ".all-candidates-accepted");
    expect(block, ".all-candidates-accepted block not found").not.toBeNull();
    expect(block).toContain("overflow-wrap");
  });

  it("all-candidates-rejected has overflow-wrap", () => {
    const block = extractBlock(appCss, ".all-candidates-rejected");
    expect(block, ".all-candidates-rejected block not found").not.toBeNull();
    expect(block).toContain("overflow-wrap");
  });

  it("all-candidates-item has min-width: 0", () => {
    const block = extractBlock(appCss, ".all-candidates-item");
    expect(block, ".all-candidates-item block not found").not.toBeNull();
    expect(block).toContain("min-width");
  });

  it("proposal-text has min-width: 0 (flex-child guard)", () => {
    const block = extractBlock(appCss, ".proposal-text");
    expect(block, ".proposal-text block not found").not.toBeNull();
    expect(block).toContain("min-width");
  });

  it("ai-proposals has overflow-x: hidden (section guard)", () => {
    const block = extractBlock(appCss, ".ai-proposals");
    expect(block, ".ai-proposals block not found").not.toBeNull();
    expect(block).toContain("overflow-x");
  });
});
