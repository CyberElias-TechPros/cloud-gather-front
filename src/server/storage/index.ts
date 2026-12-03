/**
 * File storage bootstrap. Chooses the driver once per process:
 *
 *   STORAGE_DRIVER=local (default) → ./data/uploads on disk
 *   STORAGE_DRIVER=s3              → any S3-compatible bucket (R2, B2, MinIO…)
 */
import "server-only";
import type { FileStorage } from "./types";
import { createLocalDiskStorage } from "./local";
import { createS3Storage } from "./s3";

export type {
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

const globalForStorage = globalThis as unknown as { __cloudgatherStorage?: FileStorage };

function bootstrap(): FileStorage {
  const driver = (process.env.STORAGE_DRIVER || "local").toLowerCase();
  return driver === "s3" ? createS3Storage() : createLocalDiskStorage();
}

export const storage: FileStorage = globalForStorage.__cloudgatherStorage ?? (globalForStorage.__cloudgatherStorage = bootstrap());
