import { test } from "@playwright/test";
import path from "path";

test("login screen screenshot at 390x844", async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await page.goto("/");

  // The session fetch will fail (no backend in preview), triggering the login screen.
  await page.getByRole("button", { name: "Wyślij link logowania" }).waitFor({ timeout: 10_000 });

  await page.screenshot({
    path: path.join("screenshots", "login.png"),
    fullPage: false,
  });
});
