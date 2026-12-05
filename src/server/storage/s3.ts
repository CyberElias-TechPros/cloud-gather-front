/**
 * S3-compatible FileStorage driver using AWS Signature V4.
 *
 * Works with Amazon S3, Cloudflare R2 (S3 endpoint), Backblaze B2, MinIO,
 * Wasabi, DigitalOcean Spaces… Set:
 *
 *   STORAGE_DRIVER=s3
 *   S3_BUCKET=cloudgather
 *   S3_REGION=auto            # "auto" for R2, the real region otherwise
 *   S3_ENDPOINT=https://<account>.r2.cloudflarestorage.com
 *   S3_ACCESS_KEY_ID=…
 *   S3_SECRET_ACCESS_KEY=…
 *   S3_FORCE_PATH_STYLE=true  # required for R2/MinIO
 *
 * Implemented with plain fetch + WebCrypto so no extra SDK ships.
 */
import "server-only";
import crypto from "node:crypto";
import type {
  FileStorage,
  StorageMetadata,
  ListResult,
  MultipartPart,
  MultipartUpload,
  PutBody,
  PutOptions,
  RangeOption,
  StorageObjectBody,
  StoredObject,
} from "./types";

const encoder = new TextEncoder();

interface S3Config {
  bucket: string;
  region: string;
  endpoint: string;
  accessKeyId: string;
  secretAccessKey: string;
  forcePathStyle: boolean;
}

const sha256 = (value: string | Uint8Array) => crypto.createHash("sha256").update(value).digest("hex");
const hmac = (key: crypto.BinaryLike | crypto.KeyObject, value: string) => crypto.createHmac("sha256", key).update(value).digest();

function encodeRfc3986(value: string): string {
  return encodeURIComponent(value).replace(/[!*'()]/g, (char) => `%${char.charCodeAt(0).toString(16).toUpperCase()}`);
}

const encodePath = (key: string) => key.split("/").map(encodeRfc3986).join("/");

export class S3Storage implements FileStorage {
  constructor(private readonly config: S3Config) {}

  /* ------------------------------------------------------------- signing */

  private async sign(method: string, key: string, query: Record<string, string>, headers: Record<string, string>, payloadHash: string) {
    const { accessKeyId, secretAccessKey, region } = this.config;
    const amzDate = new Date().toISOString().replace(/[:-]|\.\d{3}/g, "");
    const dateStamp = amzDate.slice(0, 8);

    const allHeaders: Record<string, string> = {
      ...headers,
      host: new URL(this.url(key)).host,
      "x-amz-date": amzDate,
      "x-amz-content-sha256": payloadHash,
    };

    const lowered = Object.fromEntries(
      Object.entries(allHeaders).map(([name, value]) => [name.toLowerCase(), String(value).trim()]),
    );
    const signedHeaders = Object.keys(lowered).sort().join(";");
    const canonicalHeaders = Object.keys(lowered)
      .sort()
      .map((name) => `${name}:${lowered[name]}\n`)
      .join("");
    const canonicalQuery = Object.keys(query)
      .sort()
      .map((name) => `${encodeRfc3986(name)}=${encodeRfc3986(query[name])}`)
      .join("&");

    const canonicalRequest = [method, this.path(key), canonicalQuery, canonicalHeaders, signedHeaders, payloadHash].join("\n");
    const scope = `${dateStamp}/${region}/s3/aws4_request`;
    const stringToSign = ["AWS4-HMAC-SHA256", amzDate, scope, sha256(canonicalRequest)].join("\n");

    const signingKey = hmac(hmac(hmac(hmac(`AWS4${secretAccessKey}`, dateStamp), region), "s3"), "aws4_request");
    const signature = crypto.createHmac("sha256", signingKey).update(stringToSign).digest("hex");

    const result = { ...allHeaders } as Record<string, string>;
    delete result.host;
    result.authorization = `AWS4-HMAC-SHA256 Credential=${accessKeyId}/${scope}, SignedHeaders=${signedHeaders}, Signature=${signature}`;
    return result;
  }

  private url(key: string, query: Record<string, string> = {}): string {
    const { endpoint, bucket, forcePathStyle } = this.config;
    const base = endpoint.replace(/\/$/, "");
    const pathPart = key ? `/${encodePath(key)}` : "";
    const search = new URLSearchParams(query).toString();
    const full = forcePathStyle ? `${base}/${bucket}${pathPart}` : `${base.replace("://", `://${bucket}.`)}${pathPart}`;
    return search ? `${full}?${search}` : full;
  }

  private path(key: string): string {
    const { bucket, forcePathStyle, endpoint } = this.config;
    const suffix = key ? `/${encodePath(key)}` : "";
    if (forcePathStyle) return `/${bucket}${suffix}`;
    const prefix = new URL(endpoint).pathname.replace(/\/$/, "");
    return `${prefix}${suffix}`;
  }

  private async request(method: string, key: string, options: {
    query?: Record<string, string>;
    headers?: Record<string, string>;
    body?: Uint8Array | string | null;
    payloadHash?: string;
  } = {}): Promise<Response> {
    const payload = options.body ?? null;
    const bytes = payload === null ? new Uint8Array(0) : typeof payload === "string" ? encoder.encode(payload) : payload;
    const payloadHash = options.payloadHash ?? sha256(bytes);
    const signed = await this.sign(method, key, options.query || {}, options.headers || {}, payloadHash);
    return fetch(this.url(key, options.query), {
      method,
      headers: signed,
      body: method === "GET" || method === "HEAD" ? undefined : (bytes as BodyInit),
    });
  }

  /* -------------------------------------------------------------- API */

  private async toStored(key: string, response: Response): Promise<StoredObject> {
    const size = Number(response.headers.get("content-length") || 0);
    const httpMetadata = {
      contentType: response.headers.get("content-type") || undefined,
      cacheControl: response.headers.get("cache-control") || undefined,
    };
    const etag = (response.headers.get("etag") || "").replace(/"/g, "");
    return {
      key,
      size,
      etag,
      httpEtag: response.headers.get("etag") || `"${etag}"`,
      httpMetadata,
      uploaded: new Date(response.headers.get("last-modified") || Date.now()),
      arrayBuffer: () => response.arrayBuffer(),
      text: () => response.text(),
      writeHttpMetadata: (headers) => {
        if (httpMetadata.contentType) headers.set("content-type", httpMetadata.contentType);
        if (httpMetadata.cacheControl) headers.set("cache-control", httpMetadata.cacheControl);
      },
    };
  }

  async head(key: string): Promise<StoredObject | null> {
    const response = await this.request("HEAD", key);
    if (!response.ok) return null;
    return this.toStored(key, response);
  }

  async get(key: string, options?: { range?: RangeOption }): Promise<StorageObjectBody | null> {
    const headers: Record<string, string> = {};
    if (options?.range) headers.range = `bytes=${options.range.offset}-${options.range.offset + options.range.length - 1}`;
    const response = await this.request("GET", key, { headers });
    if (!response.ok || !response.body) return null;
    const stored = await this.toStored(key, response);
    return {
      ...stored,
      body: response.body,
      bodyUsed: false,
      readable: response.body,
    };
  }

  async put(key: string, body: PutBody, options?: PutOptions): Promise<StoredObject> {
    const inline = body && typeof body === "object" && "body" in body ? (body as { httpMetadata?: StorageMetadata }).httpMetadata : undefined;
    const metadata: StorageMetadata = { ...(inline || {}), ...(options?.httpMetadata || {}) };
    const headers: Record<string, string> = {};
    if (metadata.contentType) headers["content-type"] = metadata.contentType;
    if (metadata.cacheControl) headers["cache-control"] = metadata.cacheControl;

    const payload = body instanceof Uint8Array ? body : body instanceof ArrayBuffer ? new Uint8Array(body) : typeof body === "string" ? body : await new Response((body as { body: ReadableStream }).body ?? (body as ReadableStream)).arrayBuffer();
    const response = await this.request("PUT", key, { headers, body: payload as Uint8Array | string });
    if (!response.ok) throw new Error(`S3 put failed (${response.status}): ${await response.text().catch(() => "")}`);
    const head = await this.head(key);
    return head ?? (await this.toStored(key, response));
  }

  async delete(keys: string | string[]): Promise<void> {
    for (const key of Array.isArray(keys) ? keys : [keys]) {
      await this.request("DELETE", key).catch(() => undefined);
    }
  }

  async list(options: { prefix?: string; cursor?: string; limit?: number } = {}): Promise<ListResult> {
    const query: Record<string, string> = { "list-type": "2", "max-keys": String(options.limit || 500) };
    if (options.prefix) query.prefix = options.prefix;
    if (options.cursor) query["continuation-token"] = options.cursor;
    const response = await this.request("GET", "", { query, payloadHash: sha256("") });
    if (!response.ok) return { objects: [], truncated: false };
    const xml = await response.text();
    const objects = [...xml.matchAll(/<Contents>([\s\S]*?)<\/Contents>/g)].map((match) => {
      const block = match[1];
      const pick = (tag: string) => block.match(new RegExp(`<${tag}>(.*?)</${tag}>`))?.[1] ?? "";
      return {
        key: pick("Key"),
        size: Number(pick("Size") || 0),
        etag: pick("ETag").replace(/&quot;|"/g, ""),
        uploaded: new Date(pick("LastModified") || Date.now()),
      };
    });
    const truncated = /<IsTruncated>true<\/IsTruncated>/.test(xml);
    const cursor = xml.match(/<NextContinuationToken>(.*?)<\/NextContinuationToken>/)?.[1];
    return { objects, truncated, cursor };
  }

  async createMultipartUpload(key: string, options?: PutOptions): Promise<MultipartUpload> {
    const headers: Record<string, string> = {};
    if (options?.httpMetadata?.contentType) headers["content-type"] = options.httpMetadata.contentType;
    const response = await this.request("POST", key, { query: { uploads: "" }, headers });
    const xml = await response.text();
    const uploadId = xml.match(/<UploadId>(.*?)<\/UploadId>/)?.[1];
    if (!response.ok || !uploadId) throw new Error(`S3 multipart init failed (${response.status}).`);
    return this.multipart(key, uploadId);
  }

  resumeMultipartUpload(key: string, uploadId: string): MultipartUpload {
    return this.multipart(key, uploadId);
  }

  private multipart(key: string, uploadId: string): MultipartUpload {
    return {
      uploadId,
      key,
      uploadPart: async (partNumber, body) => {
        const bytes = body instanceof Uint8Array ? body : new Uint8Array(body instanceof Blob ? await body.arrayBuffer() : body);
        const response = await this.request("PUT", key, { query: { partNumber: String(partNumber), uploadId }, body: bytes });
        if (!response.ok) throw new Error(`S3 part upload failed (${response.status}).`);
        const etag = (response.headers.get("etag") || "").replace(/"/g, "");
        return { partNumber, etag };
      },
      complete: async (completed: MultipartPart[]) => {
        const body = `<CompleteMultipartUpload>${[...completed]
          .sort((a, b) => a.partNumber - b.partNumber)
          .map((part) => `<Part><PartNumber>${part.partNumber}</PartNumber><ETag>"${part.etag}"</ETag></Part>`)
          .join("")}</CompleteMultipartUpload>`;
        const response = await this.request("POST", key, { query: { uploadId }, body });
        if (!response.ok) throw new Error(`S3 multipart complete failed (${response.status}): ${await response.text().catch(() => "")}`);
        const head = await this.head(key);
        if (!head) throw new Error("S3 object missing after multipart complete.");
        return head;
      },
      abort: async () => {
        await this.request("DELETE", key, { query: { uploadId }, payloadHash: sha256("") }).catch(() => undefined);
      },
    };
  }
}

export function createS3Storage(): S3Storage {
  const endpoint = process.env.S3_ENDPOINT?.trim();
  const bucket = process.env.S3_BUCKET?.trim();
  const accessKeyId = process.env.S3_ACCESS_KEY_ID?.trim();
  const secretAccessKey = process.env.S3_SECRET_ACCESS_KEY?.trim();
  if (!endpoint || !bucket || !accessKeyId || !secretAccessKey) {
    throw new Error(
      "STORAGE_DRIVER=s3 requires S3_ENDPOINT, S3_BUCKET, S3_ACCESS_KEY_ID and S3_SECRET_ACCESS_KEY. " +
        "Unset STORAGE_DRIVER to use local disk storage.",
    );
  }
  return new S3Storage({
    bucket,
    endpoint,
    accessKeyId,
    secretAccessKey,
    region: process.env.S3_REGION?.trim() || "auto",
    forcePathStyle: (process.env.S3_FORCE_PATH_STYLE || "true").toLowerCase() !== "false",
  });
}
