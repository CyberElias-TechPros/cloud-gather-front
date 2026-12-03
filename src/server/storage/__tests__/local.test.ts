/**
 * Integration tests for the local-disk FileStorage driver: put/get ranges,
 * metadata, listing, deletion and the multipart upload protocol used by the
 * resumable-upload endpoints.
 *
 * Objects are written from Buffers/streams — the real inputs from the API
 * routes (Node's File from formData is a proper Blob; jsdom's is not).
 */
import { afterAll, describe, expect, it } from "vitest";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { Readable } from "node:stream";
import { LocalDiskStorage } from "../local";

const root = fs.mkdtempSync(path.join(os.tmpdir(), "cg-storage-"));
const storage = new LocalDiskStorage(root);

const bytes = (text: string) => new Uint8Array(Buffer.from(text, "utf8"));

afterAll(() => fs.rmSync(root, { recursive: true, force: true }));

describe("LocalDiskStorage", () => {
  it("stores an object with metadata and reads it back", async () => {
    await storage.put("u1/hello.txt", bytes("hello world"), { httpMetadata: { contentType: "text/plain" } });
    const head = await storage.head("u1/hello.txt");
    expect(head?.size).toBe(11);
    expect(head?.httpMetadata.contentType).toBe("text/plain");
    expect(head?.httpEtag.startsWith('"')).toBe(true);

    const body = await storage.get("u1/hello.txt");
    expect(await body?.text()).toBe("hello world");
  });

  it("streams request bodies straight to disk", async () => {
    const stream = Readable.toWeb(Readable.from([Buffer.from("streamed")])) as ReadableStream;
    await storage.put("u1/stream.txt", stream);
    expect(await (await storage.get("u1/stream.txt"))?.text()).toBe("streamed");
  });

  it("serves byte ranges for partial downloads", async () => {
    await storage.put("u1/range.bin", new Uint8Array([0, 1, 2, 3, 4, 5, 6, 7, 8, 9]));
    const slice = await storage.get("u1/range.bin", { range: { offset: 2, length: 3 } });
    expect([...new Uint8Array(await slice!.arrayBuffer())]).toEqual([2, 3, 4]);
  });

  it("copies object metadata onto response headers", async () => {
    await storage.put("u1/avatar", new Uint8Array([137, 80]), { httpMetadata: { contentType: "image/png", cacheControl: "public, max-age=60" } });
    const body = await storage.get("u1/avatar");
    const headers = new Headers();
    body!.writeHttpMetadata(headers);
    expect(headers.get("content-type")).toBe("image/png");
    expect(headers.get("cache-control")).toBe("public, max-age=60");
  });

  it("lists by prefix, paginates with cursors and deletes", async () => {
    await storage.put("u2/a.txt", bytes("a"));
    await storage.put("u2/b.txt", bytes("b"));
    await storage.put("other/c.txt", bytes("c"));

    const first = await storage.list({ prefix: "u2/", limit: 1 });
    expect(first.objects.map((object) => object.key)).toEqual(["u2/a.txt"]);
    expect(first.truncated).toBe(true);

    const second = await storage.list({ prefix: "u2/", limit: 10, cursor: first.cursor });
    expect(second.objects.map((object) => object.key)).toEqual(["u2/b.txt"]);

    await storage.delete(["u2/a.txt", "u2/b.txt", "other/c.txt"]);
    expect(await storage.head("u2/a.txt")).toBeNull();
    expect((await storage.list({ prefix: "u2/" })).objects).toHaveLength(0);
  });

  it("completes multipart uploads in part order", async () => {
    const upload = await storage.createMultipartUpload("u3/big.bin", { httpMetadata: { contentType: "application/octet-stream" } });
    await upload.uploadPart(2, bytes("world"));
    await upload.uploadPart(1, bytes("hello "));
    const object = await upload.complete([
      { partNumber: 1, etag: "x" },
      { partNumber: 2, etag: "y" },
    ]);
    expect(object.size).toBe(11);
    expect(await (await storage.get("u3/big.bin"))?.text()).toBe("hello world");
  });

  it("aborts multipart uploads without creating the object", async () => {
    const upload = await storage.createMultipartUpload("u4/aborted.bin");
    await upload.uploadPart(1, bytes("nope"));
    await upload.abort();
    expect(await storage.head("u4/aborted.bin")).toBeNull();
  });

  it("rejects traversal outside the storage root", async () => {
    await expect(storage.put("../escape.txt", bytes("x"))).rejects.toThrow(/Invalid storage key/);
  });
});
