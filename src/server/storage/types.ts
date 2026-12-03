import "server-only";

/**
 * Object storage contract — the R2 API surface the route modules already use,
 * expressed without Cloudflare types so it runs on any Node.js host.
 *
 *   get(key, range?)   → { body, size, httpMetadata, writeHttpMetadata(headers) }
 *   put(key, body)     → metadata
 *   head/delete/list   → as R2
 *   multipart uploads  → create/resume/uploadPart/complete/abort
 *
 * Drivers: local disk (default, `data/uploads`) and S3-compatible buckets.
 */
export interface StorageMetadata {
  contentType?: string;
  cacheControl?: string;
  contentDisposition?: string;
}

export interface StoredObject {
  key: string;
  size: number;
  etag: string;
  /** Quoted ETag suitable for HTTP headers (R2 compatibility). */
  httpEtag: string;
  httpMetadata: StorageMetadata;
  uploaded: Date;
  arrayBuffer(): Promise<ArrayBuffer>;
  text(): Promise<string>;
  /** Copies object metadata (content-type etc.) onto the response headers. */
  writeHttpMetadata(headers: Headers): void;
}

export interface StorageObjectBody {
  /** Alias of `readable` — matches R2ObjectBody. */
  body: ReadableStream;
  bodyUsed: boolean;
  readable: ReadableStream;
  arrayBuffer(): Promise<ArrayBuffer>;
  text(): Promise<string>;
  get size(): number;
  httpMetadata: StorageMetadata;
  etag: string;
  httpEtag: string;
  writeHttpMetadata(headers: Headers): void;
}

export type PutBody =
  | ReadableStream
  | ArrayBuffer
  | Uint8Array
  | Blob
  | string
  | { body: ReadableStream | ArrayBuffer | Uint8Array | Blob | string; httpMetadata?: StorageMetadata };

export interface PutOptions {
  httpMetadata?: StorageMetadata;
  customMetadata?: Record<string, string>;
}

export interface ListResult {
  objects: { key: string; size: number; uploaded: Date; etag: string }[];
  truncated: boolean;
  cursor?: string;
}

export interface RangeOption {
  offset: number;
  length: number;
}

export interface MultipartPart {
  partNumber: number;
  etag: string;
}

export interface MultipartUpload {
  uploadId: string;
  key: string;
  uploadPart(partNumber: number, body: ArrayBuffer | Uint8Array | Blob): Promise<{ partNumber: number; etag: string }>;
  complete(parts: MultipartPart[]): Promise<StoredObject>;
  abort(): Promise<void>;
}

export interface FileStorage {
  get(key: string, options?: { range?: RangeOption }): Promise<StorageObjectBody | null>;
  head(key: string): Promise<StoredObject | null>;
  put(key: string, body: PutBody, options?: PutOptions): Promise<StoredObject>;
  delete(keys: string | string[]): Promise<void>;
  list(options?: { prefix?: string; cursor?: string; limit?: number }): Promise<ListResult>;
  createMultipartUpload(key: string, options?: PutOptions): Promise<MultipartUpload>;
  resumeMultipartUpload(key: string, uploadId: string): MultipartUpload;
}
