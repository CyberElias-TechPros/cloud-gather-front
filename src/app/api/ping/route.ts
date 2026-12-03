/**
 * Dependency-free liveness probe, served outside the catch-all router so it
 * answers even when the database or storage is unreachable (a load balancer's
 * "is the process alive?" question, not "are the dependencies healthy?").
 *
 * `/api/health` is the detailed probe: it is handled by the API router and checks
 * the database, storage, email, encryption and billing configuration.
 */
import { NextResponse } from "next/server";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";

export function GET() {
  return NextResponse.json({ status: "ok", app: "cloudgather", time: new Date().toISOString() });
}
