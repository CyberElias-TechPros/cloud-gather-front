import "@testing-library/jest-dom/vitest";
import { cleanup } from "@testing-library/react";
import { afterEach, vi } from "vitest";

/**
 * The App Router hooks need a mounted router; component tests run in isolation.
 * Alias `next/navigation` and `next/link` to inert stand-ins.
 */
vi.mock("next/navigation", () => import("./next-navigation-mock"));
vi.mock("next/link", () => import("./next-navigation-mock"));

if (typeof window !== "undefined") {
  // jsdom lacks an IntersectionObserver (Radix primitives probe for it).
  class IntersectionObserverStub {
    observe() {}
    unobserve() {}
    disconnect() {}
    takeRecords() {
      return [];
    }
    root = null;
    rootMargin = "";
    thresholds = [];
  }
  Object.defineProperty(window, "IntersectionObserver", { writable: true, value: IntersectionObserverStub });
  Object.defineProperty(window, "matchMedia", {
    writable: true,
    value: (query: string) => ({
      matches: false,
      media: query,
      onchange: null,
      addListener: () => undefined,
      removeListener: () => undefined,
      addEventListener: () => undefined,
      removeEventListener: () => undefined,
      dispatchEvent: () => false,
    }),
  });

  // Ensure DOM state (and the <head> mutations made by <Seo>) don't leak.
  afterEach(() => {
    cleanup();
    document.head.innerHTML = "";
    document.title = "";
  });
}
