"use client";

/** Last-resort boundary for errors thrown in the root layout itself. */
export default function GlobalError({ reset }: { error: Error & { digest?: string }; reset: () => void }) {
  return (
    <html lang="en">
      <body style={{ fontFamily: "system-ui, sans-serif", display: "grid", placeItems: "center", minHeight: "100vh", margin: 0 }}>
        <div style={{ maxWidth: "32rem", padding: "2rem", textAlign: "center" }}>
          <h1 style={{ fontSize: "1.5rem", marginBottom: "0.75rem" }}>Something went wrong</h1>
          <p style={{ color: "#555", marginBottom: "1.5rem" }}>
            CloudGather hit an unexpected error. The incident has been logged — try again in a moment.
          </p>
          <button
            onClick={() => reset()}
            style={{ padding: "0.6rem 1.2rem", borderRadius: "0.5rem", background: "#4f46e5", color: "#fff", border: 0, cursor: "pointer" }}
          >
            Try again
          </button>
        </div>
      </body>
    </html>
  );
}
