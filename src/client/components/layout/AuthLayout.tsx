"use client";

import React from "react";
import { Logo } from "@/components/brand/Logo";
import { siteConfig, footerNav } from "@/lib/site";
import { Link } from "@/lib/navigation";

/**
 * Focused, distraction-free chrome for authentication pages: brand, subtle
 * backdrop and the legal links required at sign-up.
 */
export const AuthLayout: React.FC<{ children: React.ReactNode }> = ({ children }) => (
  <div className="relative flex min-h-screen flex-col bg-dotted">
    <header className="container flex h-16 items-center px-4 sm:px-6">
      <Logo />
    </header>

    <main id="main-content" className="flex flex-1 items-center justify-center px-4 py-10 sm:px-6">
      <div className="w-full max-w-lg">{children}</div>
    </main>

    <footer className="container px-4 py-6 text-center text-xs text-muted-foreground sm:px-6">
      <p>
        © {new Date().getFullYear()} {siteConfig.name}.{" "}
        {footerNav
          .find((group) => group.title === "Legal")
          ?.links.map((link, index) => (
            <React.Fragment key={link.href}>
              {index > 0 ? " · " : null}
              <Link to={link.href} className="hover:text-foreground hover:underline">
                {link.title}
              </Link>
            </React.Fragment>
          ))}
      </p>
    </footer>
  </div>
);
