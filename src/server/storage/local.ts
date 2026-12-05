/**
 * Local-disk FileStorage driver — the zero-config default.
 *
 * Objects live under STORAGE_DIR (default `./data/uploads`) using the same
 * user-prefixed keys the R2 driver used, so backups are just a folder copy.
 * Metadata (content type, cache policy) is stored in a sidecar `.meta.json`.
 *
 * Multipart uploads are emulated exactly: parts are written to
 * `<key>.multipart/<uploadId>/<part>` and concatenated on complete.
 */
import "server-only";
import fs from "node:fs";
import fsp from "node:fs/promises";
import path from "node:path";
import crypto from "node:crypto";
import { Readable } from "node:stream";
import { pipeline } from "node:stream/promises";
import type {
  FileStorage,
  ListResult,
  MultipartPart,
  MultipartUpload,
  PutBody,
  PutOptions,
  RangeOption,
  StorageMetadata,
  StorageObjectBody,
  StoredObject,
} from "./types";

const DEFAULT_CONTENT_TYPE = "application/octet-stream";

function toStream(body: PutBody): ReadableStream | null {
  if (body instanceof ReadableStream) return body;
  if (body && typeof body === "object" && "body" in body) return toStream((body as { body: PutBody }).body);
  if (typeof body === "string") return Readable.toWeb(Readable.from([body])) as ReadableStream;
  if (Buffer.isBuffer(body) || body instanceof Uint8Array) return Readable.toWeb(Readable.from([Buffer.from(body as Uint8Array)])) as ReadableStream;
  if (body instanceof ArrayBuffer) return Readable.toWeb(Readable.from([Buffer.from(body)])) as ReadableStream;
  const blob = body as Blob;
  if (typeof blob.arrayBuffer === "function") {
    // Blob-like (jsdom/undici vary in whether .stream() exists).
    return new ReadableStream({
      async start(controller) {
        controller.enqueue(new Uint8Array(await blob.arrayBuffer()));
        controller.close();
      },
    });
  }
  return null;
}

function metadataOf(body: PutBody, options?: PutOptions): StorageMetadata {
  const inline = body && typeof body === "object" && "body" in body ? (body as { httpMetadata?: StorageMetadata }).httpMetadata : undefined;
  return { ...(inline || {}), ...(options?.httpMetadata || {}) };
}

function randomId(): string {
  return crypto.randomBytes(16).toString("base64url");
}

const safeKey = (key: string) => {
  const cleaned = key.replace(/\\/g, "/").replace(/^\/+/, "");
  if (cleaned.split("/").some((segment) => segment === "..")) throw new Error(`Invalid storage key: ${key}`);
  return cleaned;
};

export class LocalDiskStorage implements FileStorage {
  constructor(private readonly root: string) {
    fs.mkdirSync(root, { recursive: true });
  }

  private file(key: string) {
    return path.join(this.root, safeKey(key));
  }

  private async readMeta(file: string): Promise<StorageMetadata> {
    try {
      return JSON.parse(await fsp.readFile(`${file}.meta.json`, "utf8")) as StorageMetadata;
    } catch {
      return {};
    }
  }

  private async writeMeta(file: string, metadata: StorageMetadata): Promise<void> {
    await fsp.mkdir(path.dirname(file), { recursive: true });
    await fsp.writeFile(`${file}.meta.json`, JSON.stringify(metadata));
  }

  private async stat(key: string, file: string): Promise<StoredObject | null> {
    try {
      const info = await fsp.stat(file);
      if (!info.isFile()) return null;
      const httpMetadata = await this.readMeta(file);
      const etag = `"${info.size.toString(16)}-${Math.floor(info.mtimeMs).toString(16)}"`;
      return {
        key: safeKey(key),
        size: info.size,
        etag,
        httpEtag: etag,
        httpMetadata,
        uploaded: info.mtime,
        arrayBuffer: async () => {
          const data = await fsp.readFile(file);
          return data.buffer.slice(data.byteOffset, data.byteOffset + data.byteLength) as ArrayBuffer;
        },
        text: () => fsp.readFile(file, "utf8"),
        writeHttpMetadata: (headers: Headers) => {
          for (const [header, value] of Object.entries(this.headerMap(httpMetadata))) {
            if (value) headers.set(header, value);
          }
        },
      };
    } catch {
      return null;
    }
  }

  private headerMap(metadata: StorageMetadata): Record<string, string> {
    return {
      "content-type": metadata.contentType || DEFAULT_CONTENT_TYPE,
      "cache-control": metadata.cacheControl || "",
      "content-disposition": metadata.contentDisposition || "",
    };
  }

  async head(key: string): Promise<StoredObject | null> {
    return this.stat(key, this.file(key));
  }

  async get(key: string, options?: { range?: RangeOption }): Promise<StorageObjectBody | null> {
    const file = this.file(key);
    const stat = await this.stat(key, file);
    if (!stat) return null;

    const { range }: { range?: RangeOption } = options || {};
    const start = range ? Math.max(0, range.offset) : 0;
    const end = range ? Math.min(stat.size - 1, start + range.length - 1) : stat.size - 1;

    let stream: ReadableStream;
    if (stat.size === 0 || end < start) {
      stream = new Blob([]).stream();
    } else {
      stream = Readable.toWeb(fs.createReadStream(file, { start, end })) as ReadableStream;
    }

    return {
      body: stream,
      bodyUsed: false,
      readable: stream,
      size: stat.size,
      etag: stat.etag,
      httpEtag: stat.httpEtag,
      httpMetadata: stat.httpMetadata,
      writeHttpMetadata: stat.writeHttpMetadata,
      arrayBuffer: () =>
        (async () => {
          const chunks: Uint8Array[] = [];
          const reader = stream.getReader();
          for (;;) {
            const { done, value } = await reader.read();
            if (done) break;
            chunks.push(value as Uint8Array);
          }
          const merged = Buffer.concat(chunks.map((chunk) => Buffer.from(chunk)));
          return merged.buffer.slice(merged.byteOffset, merged.byteOffset + merged.byteLength) as ArrayBuffer;
        })(),
      text: async () => Buffer.from(await (async () => {
        const chunks: Uint8Array[] = [];
        const reader = stream.getReader();
        for (;;) {
          const { done, value } = await reader.read();
          if (done) break;
          chunks.push(value as Uint8Array);
        }
        return Buffer.concat(chunks.map((chunk) => Buffer.from(chunk)));
      })()).toString("utf8"),
    };
  }

  async put(key: string, body: PutBody, options?: PutOptions): Promise<StoredObject> {
    const file = this.file(key);
    await fsp.mkdir(path.dirname(file), { recursive: true });
    const stream = toStream(body);
    if (!stream) throw new Error("Unsupported storage body.");
    await pipeline(Readable.fromWeb(stream as never), fs.createWriteStream(`${file}.tmp`));
    await fsp.rename(`${file}.tmp`, file);
    await this.writeMeta(file, metadataOf(body, options));
    const stored = await this.stat(key, file);
    if (!stored) throw new Error(`Object ${key} was not persisted.`);
    return stored;
  }

  async delete(keys: string | string[]): Promise<void> {
    const list = Array.isArray(keys) ? keys : [keys];
    await Promise.all(
      list.map(async (key) => {
        const file = this.file(key);
        await fsp.rm(file, { force: true });
        await fsp.rm(`${file}.meta.json`, { force: true });
      }),
    );
  }

  async list(options: { prefix?: string; cursor?: string; limit?: number } = {}): Promise<ListResult> {
    const prefix = options.prefix || "";
    const limit = options.limit || 500;
    const startAfter = options.cursor || null;
    const keys = await this.walk(this.root);
    const objects = [];
    let cursor: string | undefined;

    for (const key of keys) {
      if (!key.startsWith(prefix)) continue;
      if (startAfter !== null && key <= startAfter) continue;
      const stat = await this.stat(key, this.file(key));
      if (!stat) continue;
      objects.push({ key, size: stat.size, uploaded: stat.uploaded, etag: stat.etag });
      if (objects.length >= limit) {
        cursor = key;
        break;
      }
    }

    return { objects, truncated: Boolean(cursor && keys.some((key) => key.startsWith(prefix) && key > cursor!)), cursor };
  }

  /** Recursively lists object keys (skipping metadata sidecars and multipart temp data). */
  private async walk(dir: string, prefix = ""): Promise<string[]> {
    let entries: fs.Dirent[] = [];
    try {
      entries = await fsp.readdir(dir, { withFileTypes: true });
    } catch {
      return [];
    }
    const keys: string[] = [];
    for (const entry of entries) {
      const key = prefix ? `${prefix}/${entry.name}` : entry.name;
      if (entry.isDirectory()) {
        if (entry.name.endsWith(".multipart")) continue;
        keys.push(...(await this.walk(path.join(dir, entry.name), key)));
      } else if (!entry.name.endsWith(".meta.json") && !entry.name.endsWith(".tmp")) {
        keys.push(key);
      }
    }
    return keys.sort();
  }

  private multipartDir(key: string, uploadId: string) {
    return path.join(this.root, `${safeKey(key)}.multipart`, uploadId);
  }

  async createMultipartUpload(key: string, options?: PutOptions): Promise<MultipartUpload> {
    const uploadId = randomId();
    const dir = this.multipartDir(key, uploadId);
    await fsp.mkdir(dir, { recursive: true });
    await fsp.writeFile(path.join(dir, "meta.json"), JSON.stringify(metadataOf({ body: "" }, options)));
    return this.multipartHandle(key, uploadId);
  }

  resumeMultipartUpload(key: string, uploadId: string): MultipartUpload {
    return this.multipartHandle(key, uploadId);
  }

  private multipartHandle(key: string, uploadId: string): MultipartUpload {
    const dir = this.multipartDir(key, uploadId);
    const keyOf = (partNumber: number) => path.join(dir, String(partNumber).padStart(6, "0"));

    return {
      uploadId,
      key,
      uploadPart: async (partNumber, body) => {
        await fsp.mkdir(dir, { recursive: true });
        const file = keyOf(partNumber);
        const buffer = Buffer.from(body instanceof Blob ? new Uint8Array(await body.arrayBuffer()) : body instanceof Uint8Array ? body : new Uint8Array(body));
        await fsp.writeFile(file, buffer);
        const etag = crypto.createHash("md5").update(buffer).digest("hex");
        return { partNumber, etag };
      },
      complete: async (parts: MultipartPart[]) => {
        const target = this.file(key);
        await fsp.mkdir(path.dirname(target), { recursive: true });
        await fsp.writeFile(`${target}.tmp`, "");
        for (const part of [...parts].sort((a, b) => a.partNumber - b.partNumber)) {
          await pipeline(fs.createReadStream(keyOf(part.partNumber)), fs.createWriteStream(`${target}.tmp`, { flags: "a" }));
        }
        await fsp.rename(`${target}.tmp`, target);
        let metadata: StorageMetadata = {};
        try {
          metadata = JSON.parse(await fsp.readFile(path.join(dir, "meta.json"), "utf8"));
        } catch {
          /* defaults */
        }
        await this.writeMeta(target, metadata);
        await fsp.rm(dir, { recursive: true, force: true });
        const stored = await this.stat(key, target);
        if (!stored) throw new Error(`Object ${key} was not persisted.`);
        return stored;
      },
      abort: async () => {
        await fsp.rm(dir, { recursive: true, force: true });
      },
    };
  }
}

export function createLocalDiskStorage(root = process.env.STORAGE_DIR || "data/uploads"): LocalDiskStorage {
  return new LocalDiskStorage(path.resolve(process.cwd(), root));
}
