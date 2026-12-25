#pragma once

#include <math.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <pthread.h>

#if defined(__ARM_NEON) || defined(__aarch64__)
#include <arm_neon.h>
#define XQOCR_USE_NEON 1
#else
#define XQOCR_USE_NEON 0
#endif

namespace xqocr {

static constexpr uint32_t OP_CONV3X3   = 1;
static constexpr uint32_t OP_DWCONV3X3 = 2;
static constexpr uint32_t OP_PWCONV1X1 = 3;
static constexpr uint32_t OP_GAP       = 4;
static constexpr uint32_t OP_LINEAR    = 5;

static constexpr uint32_t ACT_NONE  = 0;
static constexpr uint32_t ACT_RELU6 = 1;

static constexpr int kInputSize  = 36;
static constexpr int kNumClasses = 15;

struct Layer {
    uint32_t op = 0;
    uint32_t in_ch = 0;
    uint32_t out_ch = 0;
    uint32_t stride = 1;
    uint32_t act = ACT_NONE;
    const float* scales = nullptr;
    const float* bias = nullptr;
    const int8_t* weights = nullptr;
};

struct Model {
    uint8_t* owned_buf = nullptr;
    size_t buf_len = 0;
    uint32_t input_size = 0;
    uint32_t num_layers = 0;
    Layer* layers = nullptr;
    size_t max_buf_floats = 0;
};

static inline void free_model(Model* m) {
    if (!m) return;
    free(m->layers);
    free(m->owned_buf);
    free(m);
}

static inline uint32_t read_u32(const uint8_t* p) {
    uint32_t v;
    memcpy(&v, p, 4);
    return v;
}

static inline float apply_act(float v, uint32_t act) {
    if (act == ACT_RELU6) {
        if (v < 0.0f) return 0.0f;
        if (v > 6.0f) return 6.0f;
    }
    return v;
}

static inline Model* load_model(const uint8_t* data, size_t len) {
    if (!data || len < 16) return nullptr;
    if (data[0] != 'X' || data[1] != 'Q' || data[2] != 'O' || data[3] != 'C') return nullptr;
    uint32_t version = read_u32(data + 4);
    uint32_t in_size = read_u32(data + 8);
    uint32_t num_layers = read_u32(data + 12);
    if (version != 1 || in_size != kInputSize || num_layers == 0 || num_layers > 64) return nullptr;

    Model* m = static_cast<Model*>(calloc(1, sizeof(Model)));
    if (!m) return nullptr;
    m->owned_buf = static_cast<uint8_t*>(malloc(len));
    m->layers = static_cast<Layer*>(calloc(num_layers, sizeof(Layer)));
    if (!m->owned_buf || !m->layers) {
        free_model(m);
        return nullptr;
    }
    memcpy(m->owned_buf, data, len);
    m->buf_len = len;
    m->input_size = in_size;
    m->num_layers = num_layers;

    size_t off = 16;
    int cur_h = static_cast<int>(in_size);
    int cur_w = static_cast<int>(in_size);
    size_t max_floats = static_cast<size_t>(in_size) * in_size * 3;

    for (uint32_t i = 0; i < num_layers; ++i) {
        if (off + 20 > len) {
            free_model(m);
            return nullptr;
        }
        Layer& L = m->layers[i];
        L.op = read_u32(m->owned_buf + off);
        L.in_ch = read_u32(m->owned_buf + off + 4);
        L.out_ch = read_u32(m->owned_buf + off + 8);
        L.stride = read_u32(m->owned_buf + off + 12);
        L.act = read_u32(m->owned_buf + off + 16);
        off += 20;

        if (L.op == OP_GAP) {
            cur_h = 1;
            cur_w = 1;
            size_t need = L.out_ch;
            if (need > max_floats) max_floats = need;
            continue;
        }

        size_t w_cnt = 0;
        if (L.op == OP_CONV3X3) {
            w_cnt = static_cast<size_t>(L.out_ch) * L.in_ch * 9;
            cur_h = (cur_h + 2 - 3) / static_cast<int>(L.stride) + 1;
            cur_w = (cur_w + 2 - 3) / static_cast<int>(L.stride) + 1;
        } else if (L.op == OP_DWCONV3X3) {
            w_cnt = static_cast<size_t>(L.out_ch) * 9;
            cur_h = (cur_h + 2 - 3) / static_cast<int>(L.stride) + 1;
            cur_w = (cur_w + 2 - 3) / static_cast<int>(L.stride) + 1;
        } else if (L.op == OP_PWCONV1X1) {
            w_cnt = static_cast<size_t>(L.out_ch) * L.in_ch;
        } else if (L.op == OP_LINEAR) {
            w_cnt = static_cast<size_t>(L.out_ch) * L.in_ch;
        } else {
            free_model(m);
            return nullptr;
        }

        size_t scales_bytes = static_cast<size_t>(L.out_ch) * 4;
        size_t bias_bytes = static_cast<size_t>(L.out_ch) * 4;
        if (off + scales_bytes + bias_bytes + w_cnt > len) {
            free_model(m);
            return nullptr;
        }
        L.scales = reinterpret_cast<const float*>(m->owned_buf + off);
        off += scales_bytes;
        L.bias = reinterpret_cast<const float*>(m->owned_buf + off);
        off += bias_bytes;
        L.weights = reinterpret_cast<const int8_t*>(m->owned_buf + off);
        off += w_cnt;

        size_t need = static_cast<size_t>(L.out_ch) * cur_h * cur_w;
        if (need > max_floats) max_floats = need;
    }

    if (off != len) {
        free_model(m);
        return nullptr;
    }
    m->max_buf_floats = max_floats;
    return m;
}

// Dot product between float32 activations[n] and int8 weights[n] (NEON accelerated on arm64)
static inline float dot_f32_i8(const float* a, const int8_t* w, int n) {
    int i = 0;
#if XQOCR_USE_NEON
    float32x4_t acc0 = vdupq_n_f32(0.0f);
    float32x4_t acc1 = vdupq_n_f32(0.0f);
    for (; i + 8 <= n; i += 8) {
        int8x8_t w8 = vld1_s8(w + i);
        int16x8_t w16 = vmovl_s8(w8);
        float32x4_t wf0 = vcvtq_f32_s32(vmovl_s16(vget_low_s16(w16)));
        float32x4_t wf1 = vcvtq_f32_s32(vmovl_s16(vget_high_s16(w16)));
        acc0 = vfmaq_f32(acc0, vld1q_f32(a + i), wf0);
        acc1 = vfmaq_f32(acc1, vld1q_f32(a + i + 4), wf1);
    }
    float32x4_t acc = vaddq_f32(acc0, acc1);
    float sum = vaddvq_f32(acc);
#else
    float sum = 0.0f;
#endif
    for (; i < n; ++i) {
        sum += a[i] * static_cast<float>(w[i]);
    }
    return sum;
}

// Forward pass for a single 36x36x3 RGB patch in HWC layout -> 15 logits.
// Uses NHWC internal layout so PWCONV1X1 is a contiguous dot_f32_i8 over in_ch!
static inline void infer_single_patch(
    const Model* m,
    const uint8_t* patch_rgb,
    float* buf_a,
    float* buf_b,
    float* out_logits
) {
    // Load uint8 RGB [36, 36, 3] -> float32 [-1, 1] in buf_a (HWC)
    constexpr int in_elems = kInputSize * kInputSize * 3;
    constexpr float inv127_5 = 1.0f / 127.5f;
    for (int i = 0; i < in_elems; ++i) {
        buf_a[i] = static_cast<float>(patch_rgb[i]) * inv127_5 - 1.0f;
    }

    float* src = buf_a;
    float* dst = buf_b;
    int h = kInputSize;
    int w = kInputSize;

    for (uint32_t li = 0; li < m->num_layers; ++li) {
        const Layer& L = m->layers[li];
        const int in_ch = static_cast<int>(L.in_ch);
        const int out_ch = static_cast<int>(L.out_ch);
        const int stride = static_cast<int>(L.stride);

        if (L.op == OP_CONV3X3) {
            const int oh = (h + 2 - 3) / stride + 1;
            const int ow = (w + 2 - 3) / stride + 1;
            for (int oy = 0; oy < oh; ++oy) {
                for (int ox = 0; ox < ow; ++ox) {
                    float* out_px = dst + (oy * ow + ox) * out_ch;
                    const int iy0 = oy * stride - 1;
                    const int ix0 = ox * stride - 1;
                    for (int oc = 0; oc < out_ch; ++oc) {
                        const int8_t* w_oc = L.weights + oc * in_ch * 9;
                        float acc = 0.0f;
                        for (int ky = 0; ky < 3; ++ky) {
                            const int iy = iy0 + ky;
                            if (iy < 0 || iy >= h) continue;
                            for (int kx = 0; kx < 3; ++kx) {
                                const int ix = ix0 + kx;
                                if (ix < 0 || ix >= w) continue;
                                const float* in_px = src + (iy * w + ix) * in_ch;
                                const int k_off = ky * 3 + kx;
                                for (int ic = 0; ic < in_ch; ++ic) {
                                    acc += in_px[ic] * static_cast<float>(w_oc[ic * 9 + k_off]);
                                }
                            }
                        }
                        out_px[oc] = apply_act(acc * L.scales[oc] + L.bias[oc], L.act);
                    }
                }
            }
            h = oh;
            w = ow;
        } else if (L.op == OP_DWCONV3X3) {
            const int oh = (h + 2 - 3) / stride + 1;
            const int ow = (w + 2 - 3) / stride + 1;
            for (int oy = 0; oy < oh; ++oy) {
                const int iy0 = oy * stride - 1;
                for (int ox = 0; ox < ow; ++ox) {
                    const int ix0 = ox * stride - 1;
                    float* out_px = dst + (oy * ow + ox) * out_ch;
                    memset(out_px, 0, static_cast<size_t>(out_ch) * sizeof(float));
                    for (int ky = 0; ky < 3; ++ky) {
                        const int iy = iy0 + ky;
                        if (iy < 0 || iy >= h) continue;
                        for (int kx = 0; kx < 3; ++kx) {
                            const int ix = ix0 + kx;
                            if (ix < 0 || ix >= w) continue;
                            const float* in_px = src + (iy * w + ix) * out_ch;
                            const int k_off = ky * 3 + kx;
                            for (int c = 0; c < out_ch; ++c) {
                                out_px[c] += in_px[c] * static_cast<float>(L.weights[c * 9 + k_off]);
                            }
                        }
                    }
                    for (int c = 0; c < out_ch; ++c) {
                        out_px[c] = apply_act(out_px[c] * L.scales[c] + L.bias[c], L.act);
                    }
                }
            }
            h = oh;
            w = ow;
        } else if (L.op == OP_PWCONV1X1) {
            const int spatial = h * w;
            for (int s = 0; s < spatial; ++s) {
                const float* in_px = src + s * in_ch;
                float* out_px = dst + s * out_ch;
                for (int oc = 0; oc < out_ch; ++oc) {
                    const int8_t* w_oc = L.weights + oc * in_ch;
                    float acc = dot_f32_i8(in_px, w_oc, in_ch);
                    out_px[oc] = apply_act(acc * L.scales[oc] + L.bias[oc], L.act);
                }
            }
        } else if (L.op == OP_GAP) {
            const int spatial = h * w;
            const float inv_sp = 1.0f / static_cast<float>(spatial);
            memset(dst, 0, static_cast<size_t>(in_ch) * sizeof(float));
            for (int s = 0; s < spatial; ++s) {
                const float* in_px = src + s * in_ch;
                for (int c = 0; c < in_ch; ++c) {
                    dst[c] += in_px[c];
                }
            }
            for (int c = 0; c < in_ch; ++c) {
                dst[c] *= inv_sp;
            }
            h = 1;
            w = 1;
        } else if (L.op == OP_LINEAR) {
            for (int oc = 0; oc < out_ch; ++oc) {
                const int8_t* w_oc = L.weights + oc * in_ch;
                float acc = dot_f32_i8(src, w_oc, in_ch);
                dst[oc] = apply_act(acc * L.scales[oc] + L.bias[oc], L.act);
            }
        }

        float* tmp = src;
        src = dst;
        dst = tmp;
    }

    memcpy(out_logits, src, kNumClasses * sizeof(float));
}

// Exact deterministic bilinear crop matching Python model.py::exact_bilinear_crop
static inline void extract_cell_patch_argb(
    const int32_t* argb,
    int img_w,
    int img_h,
    float x0,
    float y0,
    float x1,
    float y1,
    uint8_t* out_rgb
) {
    const float span_x = (x1 - x0) / static_cast<float>(kInputSize);
    const float span_y = (y1 - y0) / static_cast<float>(kInputSize);
    const float max_x = static_cast<float>(img_w - 1);
    const float max_y = static_cast<float>(img_h - 1);

    for (int oy = 0; oy < kInputSize; ++oy) {
        float sy = y0 + (static_cast<float>(oy) + 0.5f) * span_y - 0.5f;
        if (sy < 0.0f) sy = 0.0f;
        if (sy > max_y) sy = max_y;
        int y_lo = static_cast<int>(floorf(sy));
        int y_hi = (y_lo + 1 < img_h) ? (y_lo + 1) : (img_h - 1);
        float wy = sy - static_cast<float>(y_lo);
        float wy0 = 1.0f - wy;

        const int32_t* row0 = argb + y_lo * img_w;
        const int32_t* row1 = argb + y_hi * img_w;
        uint8_t* out_row = out_rgb + oy * kInputSize * 3;

        for (int ox = 0; ox < kInputSize; ++ox) {
            float sx = x0 + (static_cast<float>(ox) + 0.5f) * span_x - 0.5f;
            if (sx < 0.0f) sx = 0.0f;
            if (sx > max_x) sx = max_x;
            int x_lo = static_cast<int>(floorf(sx));
            int x_hi = (x_lo + 1 < img_w) ? (x_lo + 1) : (img_w - 1);
            float wx = sx - static_cast<float>(x_lo);
            float wx0 = 1.0f - wx;

            const int32_t p00 = row0[x_lo];
            const int32_t p01 = row0[x_hi];
            const int32_t p10 = row1[x_lo];
            const int32_t p11 = row1[x_hi];

            const float w00 = wy0 * wx0;
            const float w01 = wy0 * wx;
            const float w10 = wy * wx0;
            const float w11 = wy * wx;

            float r = w00 * ((p00 >> 16) & 0xFF) + w01 * ((p01 >> 16) & 0xFF)
                    + w10 * ((p10 >> 16) & 0xFF) + w11 * ((p11 >> 16) & 0xFF);
            float g = w00 * ((p00 >> 8) & 0xFF) + w01 * ((p01 >> 8) & 0xFF)
                    + w10 * ((p10 >> 8) & 0xFF) + w11 * ((p11 >> 8) & 0xFF);
            float b = w00 * (p00 & 0xFF) + w01 * (p01 & 0xFF)
                    + w10 * (p10 & 0xFF) + w11 * (p11 & 0xFF);

            int ri = static_cast<int>(floorf(r + 0.5f));
            int gi = static_cast<int>(floorf(g + 0.5f));
            int bi = static_cast<int>(floorf(b + 0.5f));
            out_row[ox * 3 + 0] = static_cast<uint8_t>(ri < 0 ? 0 : (ri > 255 ? 255 : ri));
            out_row[ox * 3 + 1] = static_cast<uint8_t>(gi < 0 ? 0 : (gi > 255 ? 255 : gi));
            out_row[ox * 3 + 2] = static_cast<uint8_t>(bi < 0 ? 0 : (bi > 255 ? 255 : bi));
        }
    }
}

struct WorkerArgs {
    const Model* model;
    const uint8_t* patches;
    float* out_logits;
    int start_idx;
    int end_idx;
};

static void* worker_entry(void* arg) {
    WorkerArgs* wa = static_cast<WorkerArgs*>(arg);
    const size_t buf_sz = wa->model->max_buf_floats;
    float* buf_a = static_cast<float*>(malloc(buf_sz * sizeof(float)));
    float* buf_b = static_cast<float*>(malloc(buf_sz * sizeof(float)));
    if (buf_a && buf_b) {
        constexpr size_t patch_stride = kInputSize * kInputSize * 3;
        for (int i = wa->start_idx; i < wa->end_idx; ++i) {
            infer_single_patch(
                wa->model,
                wa->patches + static_cast<size_t>(i) * patch_stride,
                buf_a,
                buf_b,
                wa->out_logits + static_cast<size_t>(i) * kNumClasses
            );
        }
    }
    free(buf_a);
    free(buf_b);
    return nullptr;
}

static inline void infer_batch(const Model* m, const uint8_t* patches_rgb, int count, float* out_logits) {
    if (!m || !patches_rgb || !out_logits || count <= 0) return;
    int num_threads = (count >= 32) ? 4 : 1;
    if (num_threads == 1) {
        WorkerArgs wa{m, patches_rgb, out_logits, 0, count};
        worker_entry(&wa);
        return;
    }
    pthread_t threads[4];
    WorkerArgs args[4];
    int spawned = 0;
    for (int t = 0; t < num_threads; ++t) {
        int s = (count * t) / num_threads;
        int e = (count * (t + 1)) / num_threads;
        args[t] = WorkerArgs{m, patches_rgb, out_logits, s, e};
        if (t == num_threads - 1) {
            // Run last shard on calling thread to save one thread spawn
            worker_entry(&args[t]);
        } else if (pthread_create(&threads[t], nullptr, worker_entry, &args[t]) == 0) {
            spawned++;
        } else {
            worker_entry(&args[t]);
        }
    }
    for (int t = 0; t < spawned; ++t) {
        pthread_join(threads[t], nullptr);
    }
}

static inline void extract_and_infer_90_argb(
    const Model* m,
    const int32_t* argb,
    int img_w,
    int img_h,
    float gx0,
    float gy0,
    float gx1,
    float gy1,
    float pad_ratio,
    float* out_logits
) {
    if (!m || !argb || !out_logits || img_w <= 1 || img_h <= 1) return;
    constexpr int kCells = 90;
    constexpr size_t patch_bytes = kInputSize * kInputSize * 3;
    uint8_t* patches = static_cast<uint8_t*>(malloc(kCells * patch_bytes));
    if (!patches) return;

    const float dx = (gx1 - gx0) / 8.0f;
    const float dy = (gy1 - gy0) / 9.0f;
    const float half_w = dx * pad_ratio * 0.5f;
    const float half_h = dy * pad_ratio * 0.5f;

    int idx = 0;
    for (int r = 0; r < 10; ++r) {
        const float cy = gy0 + static_cast<float>(r) * dy;
        for (int c = 0; c < 9; ++c) {
            const float cx = gx0 + static_cast<float>(c) * dx;
            extract_cell_patch_argb(
                argb, img_w, img_h,
                cx - half_w, cy - half_h,
                cx + half_w, cy + half_h,
                patches + static_cast<size_t>(idx) * patch_bytes
            );
            ++idx;
        }
    }

    infer_batch(m, patches, kCells, out_logits);
    free(patches);
}

}  // namespace xqocr
