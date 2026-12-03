package com.jlj.kuiklybase.holm

import com.jlj.kuiklybase.holm.gltf.GltfDocument
import com.jlj.kuiklybase.holm.gltf.GltfImage
import com.jlj.kuiklybase.holm.gltf.GltfImageDecoders
import com.jlj.kuiklybase.holm.gltf.GltfMesh
import com.jlj.kuiklybase.holm.gltf.GltfMinimalGlb
import com.jlj.kuiklybase.holm.gltf.GltfParseException
import kotlinx.browser.window
import org.khronos.webgl.ArrayBuffer
import org.khronos.webgl.Float32Array
import org.khronos.webgl.Uint8Array
import org.khronos.webgl.Uint32Array
import org.w3c.fetch.Response
import kotlin.js.Promise

/**
 * @CreateDate: 2026/11/19
 * @Author: jlj
 * @Description: H5 Model Present — 异步 fetch+Worker parse；WebGL / wgpu ModelPass 出画。
 */
internal object HolmJsModelPresenter {

    fun attach(view: KRHolmSurfaceView, content: HolmModelContent) {
        val gen = view.nextModelLoadGen()
        view.enterModelPresentMode(content)
        waitDracoReady()
            .then { loadBytes(content) }
            .then { bytes ->
                if (gen != view.modelLoadGen()) return@then null
                parseOffMain(bytes, gen, view, content)
            }
            .catch { err ->
                if (gen != view.modelLoadGen()) return@catch
                val msg = (err as? Throwable)?.message
                    ?: err?.toString()
                    ?: "load failed"
                view.onModelLoadFailed("MODEL_LOAD", msg)
            }
    }

    fun detach(view: KRHolmSurfaceView) {
        cancelPending(view)
        view.exitModelPresentMode()
    }

    fun cancelPending(view: KRHolmSurfaceView) {
        view.bumpModelLoadGen()
    }

    /** 热换皮 / 首帧：bytes 同步 decode；URI 走 fetch（assets 相对路径）。 */
    fun resolveAlbedo(content: HolmModelContent): Promise<GltfImage?> {
        content.albedoOverrideBytes?.let { bytes ->
            return try {
                Promise.resolve(HolmModelAppearance.decodeAlbedoBytes(bytes))
            } catch (t: Throwable) {
                Promise.reject(t)
            }
        }
        val uri = content.albedoOverrideUri?.trim().orEmpty()
        if (uri.isEmpty()) {
            return Promise.resolve(null)
        }
        return fetchBytes(uri.removePrefix("/")).then { bytes ->
            HolmModelAppearance.decodeAlbedoBytes(bytes)
        }
    }

    /**
     * Worker 优先（mesh+Draco）；贴图像素主线程 createImageBitmap。
     * 失败再异步主线程 parse（JPEG 经浏览器解码后注入 [GltfImageDecoders]）。
     */
    private fun parseOffMain(
        bytes: ByteArray,
        gen: Int,
        view: KRHolmSurfaceView,
        content: HolmModelContent,
    ): Promise<Unit> {
        return Promise { resolveOuter, _ ->
            fun deliver(doc: GltfDocument) {
                if (gen == view.modelLoadGen()) {
                    view.onModelDocumentReady(content, doc)
                }
                resolveOuter.invoke(Unit)
            }
            fun fail(err: dynamic) {
                if (gen == view.modelLoadGen()) {
                    val msg = when (err) {
                        is GltfParseException -> err.message ?: "parse failed"
                        is Throwable -> err.message ?: err::class.simpleName ?: "load failed"
                        else -> err?.asDynamic()?.message?.toString()
                            ?: err?.toString()
                            ?: "load failed"
                    }
                    view.onModelLoadFailed("MODEL_LOAD", msg)
                }
                resolveOuter.invoke(Unit)
            }
            // 显式嵌套 then：Kotlin/JS catch 返回 Promise 不会 flatten
            parseInWorker(bytes).then(
                onFulfilled = { doc -> deliver(doc) },
                onRejected = {
                    parseOnMainAsync(bytes).then(
                        onFulfilled = { doc -> deliver(doc) },
                        onRejected = { err -> fail(err) },
                    )
                },
            )
        }
    }

    private fun parseInWorker(bytes: ByteArray): Promise<GltfDocument> {
        return Promise { resolve, reject ->
            val hasWorker = js("typeof Worker !== 'undefined'").unsafeCast<Boolean>()
            if (!hasWorker) {
                reject.invoke(GltfParseException("Worker unavailable"))
                return@Promise
            }
            try {
                val script = HolmJsModelParseWorkerSource.SCRIPT
                val u8 = byteArrayToUint8Array(bytes)
                js(
                    """
                    (function(script, u8, ok, fail) {
                      var blob = new Blob([script], { type: 'application/javascript' });
                      var url = URL.createObjectURL(blob);
                      var worker = new Worker(url);
                      var settled = false;
                      var timer = 0;
                      function finish(fn, arg) {
                        if (settled) return;
                        settled = true;
                        if (timer) { try { clearTimeout(timer); } catch (e0) {} }
                        try { worker.terminate(); } catch (e1) {}
                        try { URL.revokeObjectURL(url); } catch (e2) {}
                        fn(arg);
                      }
                      // Tokyo 等大 Draco：12s 不够；贴图已不再逼回主线程全量 parse
                      timer = setTimeout(function() {
                        finish(fail, new Error('parse worker timeout'));
                      }, 90000);
                      worker.onmessage = function(ev) {
                        var d = ev.data || {};
                        if (d.ok) finish(ok, d);
                        else finish(fail, new Error(d.err || 'parse worker failed'));
                      };
                      worker.onerror = function(e) {
                        finish(fail, e);
                      };
                      try {
                        var ab = u8.buffer.slice(u8.byteOffset, u8.byteOffset + u8.byteLength);
                        var base = (typeof location !== 'undefined' && location.origin)
                          ? (location.origin + '/')
                          : '/';
                        worker.postMessage({ ab: ab, base: base }, [ab]);
                      } catch (e) {
                        finish(fail, e);
                      }
                    })
                    """,
                ).unsafeCast<(String, Uint8Array, (dynamic) -> Unit, (dynamic) -> Unit) -> Unit>()(
                    script,
                    u8,
                    { data ->
                        try {
                            val mime = data.textureMime as? String
                            val tex = data.textureBytes
                            if (!mime.isNullOrBlank() && tex != null) {
                                decodeBrowserImage(mime, tex.unsafeCast<Uint8Array>()).then(
                                    onFulfilled = { img ->
                                        try {
                                            resolve.invoke(documentFromWorkerData(data, img))
                                        } catch (t: Throwable) {
                                            reject.invoke(t)
                                        }
                                    },
                                    onRejected = { err ->
                                        val msg = err?.asDynamic()?.message?.toString()
                                            ?: err?.toString()
                                            ?: "createImageBitmap failed"
                                        reject.invoke(GltfParseException(msg))
                                    },
                                )
                            } else {
                                resolve.invoke(documentFromWorkerData(data, null))
                            }
                        } catch (t: Throwable) {
                            reject.invoke(t)
                        }
                    },
                    { err ->
                        val msg = (err as? Throwable)?.message
                            ?: err?.asDynamic()?.message?.toString()
                            ?: err?.toString()
                            ?: "parse worker failed"
                        reject.invoke(GltfParseException(msg))
                    },
                )
            } catch (t: Throwable) {
                reject.invoke(t)
            }
        }
    }

    /** Worker 失败时：浏览器解码 materials[0] 贴图后注入 decoder，再 sync parse。 */
    private fun parseOnMainAsync(bytes: ByteArray): Promise<GltfDocument> {
        val u8 = byteArrayToUint8Array(bytes)
        return Promise<GltfDocument> { resolve, reject ->
            extractMat0ImageBytes(u8).then(
                onFulfilled = { sliced: dynamic? ->
                    if (sliced == null) {
                        try {
                            resolve.invoke(GltfDocument.parse(bytes))
                        } catch (t: Throwable) {
                            reject.invoke(t)
                        }
                    } else {
                        val mime = sliced.asDynamic().mime as String
                        val texU8 = sliced.asDynamic().bytes.unsafeCast<Uint8Array>()
                        decodeBrowserImage(mime, texU8).then(
                            onFulfilled = { img: GltfImage ->
                                GltfImageDecoders.setDefault { _, _ -> img }
                                try {
                                    resolve.invoke(GltfDocument.parse(bytes))
                                } catch (t: Throwable) {
                                    reject.invoke(t)
                                } finally {
                                    GltfImageDecoders.setDefault(null)
                                }
                            },
                            onRejected = { err -> reject.invoke(err) },
                        )
                    }
                },
                onRejected = { err -> reject.invoke(err) },
            )
        }
    }

    private fun extractMat0ImageBytes(glbU8: Uint8Array): Promise<dynamic?> {
        return Promise { resolve, reject ->
            js(
                """
                (function(u8, ok, fail) {
                  try {
                    function u32(a, o) {
                      return a[o] | (a[o+1] << 8) | (a[o+2] << 16) | (a[o+3] << 24);
                    }
                    if (u8.length < 12 || u32(u8, 0) !== 0x46546C67) { ok(null); return; }
                    var length = u32(u8, 8);
                    var off = 12;
                    var jsonText = null;
                    var bin = null;
                    while (off + 8 <= length) {
                      var clen = u32(u8, off);
                      var ctype = u32(u8, off + 4);
                      off += 8;
                      if (ctype === 0x4E4F534A) {
                        jsonText = new TextDecoder('utf-8').decode(u8.subarray(off, off + clen)).replace(/\0+$/, '');
                      } else if (ctype === 0x004E4942) {
                        bin = u8.subarray(off, off + clen);
                      }
                      off += clen;
                    }
                    if (!jsonText || !bin) { ok(null); return; }
                    var root = JSON.parse(jsonText);
                    var mats = root.materials || [];
                    if (!mats.length) { ok(null); return; }
                    var pbr = (mats[0].pbrMetallicRoughness) || {};
                    var texInfo = pbr.baseColorTexture;
                    if (!texInfo) { ok(null); return; }
                    var texIndex = typeof texInfo.index === 'number' ? texInfo.index : -1;
                    var textures = root.textures || [];
                    if (texIndex < 0 || texIndex >= textures.length) { fail(new Error('baseColorTexture index OOB')); return; }
                    var source = typeof textures[texIndex].source === 'number' ? textures[texIndex].source : -1;
                    var images = root.images || [];
                    if (source < 0 || source >= images.length) { fail(new Error('texture source OOB')); return; }
                    var image = images[source];
                    var mime = image.mimeType || '';
                    var viewIndex = typeof image.bufferView === 'number' ? image.bufferView : -1;
                    var views = root.bufferViews || [];
                    if (!mime || viewIndex < 0 || viewIndex >= views.length) { fail(new Error('image bufferView/mime missing')); return; }
                    var view = views[viewIndex];
                    var bo = view.byteOffset || 0;
                    var bl = typeof view.byteLength === 'number' ? view.byteLength : 0;
                    if (bo < 0 || bl <= 0 || bo + bl > bin.length) { fail(new Error('image slice OOB')); return; }
                    var bytes = new Uint8Array(bl);
                    bytes.set(bin.subarray(bo, bo + bl));
                    ok({ mime: mime, bytes: bytes });
                  } catch (e) { fail(e); }
                })
                """,
            ).unsafeCast<(Uint8Array, (dynamic?) -> Unit, (dynamic) -> Unit) -> Unit>()(
                glbU8,
                { resolve.invoke(it) },
                { reject.invoke(it) },
            )
        }
    }

    private fun decodeBrowserImage(mime: String, bytes: Uint8Array): Promise<GltfImage> {
        return Promise { resolve, reject ->
            js(
                """
                (function(mime, u8, ok, fail) {
                  if (typeof createImageBitmap !== 'function') {
                    fail(new Error('createImageBitmap unavailable'));
                    return;
                  }
                  var blob = new Blob([u8], { type: mime || 'application/octet-stream' });
                  createImageBitmap(blob).then(function(bmp) {
                    try {
                      var c = document.createElement('canvas');
                      c.width = bmp.width;
                      c.height = bmp.height;
                      var ctx = c.getContext('2d');
                      if (!ctx) { fail(new Error('2d context unavailable')); return; }
                      ctx.drawImage(bmp, 0, 0);
                      var img = ctx.getImageData(0, 0, c.width, c.height);
                      var rgba = new Uint8Array(img.data.buffer.slice(0));
                      if (bmp.close) try { bmp.close(); } catch (e0) {}
                      ok({ w: c.width, h: c.height, rgba: rgba });
                    } catch (e) { fail(e); }
                  }).catch(fail);
                })
                """,
            ).unsafeCast<(String, Uint8Array, (dynamic) -> Unit, (dynamic) -> Unit) -> Unit>()(
                mime,
                bytes,
                { raw ->
                    try {
                        val w = (raw.w as Number).toInt()
                        val h = (raw.h as Number).toInt()
                        val rgbaU8 = raw.rgba.unsafeCast<Uint8Array>()
                        val rgba = ByteArray(rgbaU8.length)
                        val dyn = rgbaU8.asDynamic()
                        for (i in rgba.indices) {
                            rgba[i] = (dyn[i] as Number).toByte()
                        }
                        if (w <= 0 || h <= 0 || rgba.size < w * h * 4) {
                            reject.invoke(GltfParseException("createImageBitmap bad size"))
                        } else {
                            resolve.invoke(GltfImage(width = w, height = h, rgba = rgba))
                        }
                    } catch (t: Throwable) {
                        reject.invoke(t)
                    }
                },
                { err ->
                    val msg = err?.asDynamic()?.message?.toString()
                        ?: err?.toString()
                        ?: "image decode failed"
                    reject.invoke(GltfParseException(msg))
                },
            )
        }
    }

    private fun documentFromWorkerData(data: dynamic, baseColorImage: GltfImage?): GltfDocument {
        val bc = data.baseColor
        val baseColor = floatArrayOf(
            ((bc[0] as? Number)?.toFloat() ?: 1f),
            ((bc[1] as? Number)?.toFloat() ?: 1f),
            ((bc[2] as? Number)?.toFloat() ?: 1f),
            ((bc[3] as? Number)?.toFloat() ?: 1f),
        )
        val meshesJs = data.meshes
        val meshCount = (meshesJs.length as Number).toInt()
        val meshes = ArrayList<GltfMesh>(meshCount)
        for (i in 0 until meshCount) {
            val m = meshesJs[i]
            val name = (m.name as? String) ?: "mesh$i"
            meshes += GltfMesh(
                name = name,
                positions = float32ToFloatArray(m.positions.unsafeCast<Float32Array>()),
                normals = float32ToFloatArray(m.normals.unsafeCast<Float32Array>()),
                uvs = float32ToFloatArray(m.uvs.unsafeCast<Float32Array>()),
                indices = uint32ToIntArray(m.indices.unsafeCast<Uint32Array>()),
            )
        }
        val metallic = (data.metallicFactor as? Number)?.toFloat() ?: 1f
        val roughness = (data.roughnessFactor as? Number)?.toFloat() ?: 1f
        return GltfDocument(
            meshes = meshes,
            baseColorFactor = baseColor,
            baseColorImage = baseColorImage,
            metallicFactor = metallic,
            roughnessFactor = roughness,
        )
    }

    private fun float32ToFloatArray(arr: Float32Array): FloatArray {
        val len = arr.length
        val out = FloatArray(len)
        val dyn = arr.asDynamic()
        for (i in 0 until len) {
            out[i] = (dyn[i] as Number).toFloat()
        }
        return out
    }

    private fun uint32ToIntArray(arr: Uint32Array): IntArray {
        val len = arr.length
        val out = IntArray(len)
        val dyn = arr.asDynamic()
        for (i in 0 until len) {
            out[i] = (dyn[i] as Number).toInt()
        }
        return out
    }

    private fun byteArrayToUint8Array(bytes: ByteArray): Uint8Array {
        val u8 = Uint8Array(bytes.size)
        val dyn = u8.asDynamic()
        for (i in bytes.indices) {
            dyn[i] = bytes[i].toInt() and 0xFF
        }
        return u8
    }

    /** 对齐 __kmpWgpu.ready：短轮询 Draco wasm；超时后仍继续（decode 失败走 MODEL_LOAD）。 */
    private fun waitDracoReady(): Promise<Unit> {
        return Promise { resolve, _ ->
            js(
                """
                (function(ok) {
                  if (window.__kmpDraco && window.__kmpDraco.ready === true) { ok(); return; }
                  var n = 0;
                  var t = setInterval(function() {
                    n++;
                    if (window.__kmpDraco && window.__kmpDraco.ready === true) {
                      clearInterval(t); ok();
                    } else if (window.__kmpDraco && window.__kmpDraco.error) {
                      clearInterval(t); ok();
                    } else if (n >= 40) {
                      clearInterval(t); ok();
                    }
                  }, 50);
                })
                """,
            ).unsafeCast<(() -> Unit) -> Unit>()({ resolve.invoke(Unit) })
        }
    }

    private fun loadBytes(content: HolmModelContent): Promise<ByteArray> {
        content.bytes?.let { return Promise.resolve(it) }
        val asset = content.assetPath
        if (!asset.isNullOrBlank()) {
            val cleaned = asset.removePrefix("/")
            return fetchBytes(cleaned).catch { err ->
                if (cleaned.contains("hero.glb")) {
                    GltfMinimalGlb.buildHeroCubeGlb()
                } else {
                    val detail = (err as? Throwable)?.message ?: err?.toString() ?: "fetch failed"
                    throw GltfParseException("H5 asset missing: $cleaned ($detail)")
                }
            }
        }
        val uri = content.fileUri
        if (!uri.isNullOrBlank()) {
            if (uri.startsWith("http://", ignoreCase = true) ||
                uri.startsWith("https://", ignoreCase = true)
            ) {
                return Promise.reject(GltfParseException("H5 fileUri http forbidden (ADR 0020): $uri"))
            }
            return fetchBytes(uri)
        }
        return Promise.reject(GltfParseException("HolmModelContent has no bytes/asset/fileUri"))
    }

    private fun fetchBytes(path: String): Promise<ByteArray> {
        return window.fetch(path).then { response ->
            val res = response.unsafeCast<Response>()
            if (!res.ok) {
                throw GltfParseException("fetch HTTP ${res.status}: $path")
            }
            res.arrayBuffer()
        }.then { ab ->
            arrayBufferToByteArray(ab.unsafeCast<ArrayBuffer>())
        }
    }

    private fun arrayBufferToByteArray(ab: ArrayBuffer): ByteArray {
        val u8 = Uint8Array(ab)
        val len = u8.length
        val out = ByteArray(len)
        val dyn = u8.asDynamic()
        for (i in 0 until len) {
            out[i] = (dyn[i] as Number).toByte()
        }
        return out
    }
}
