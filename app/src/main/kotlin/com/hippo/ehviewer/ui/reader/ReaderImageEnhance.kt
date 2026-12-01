package com.hippo.ehviewer.ui.reader

import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.unit.IntSize
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 阅读器实时 GPU 画质增强模式。
 */
internal enum class ReaderImageEnhanceMode(val prefValue: Int) {
    OFF(0),
    FSR_UPSCALE(1),
    ANIME4K_PRO(2),
    MANGA_CLEAN(3),
    ;

    companion object {
        val VALID_PREF_RANGE: IntRange = 0..3

        fun fromPrefValue(value: Int): ReaderImageEnhanceMode =
            entries.firstOrNull { it.prefValue == value } ?: OFF
    }
}

/**
 * 面板内“按住对比原图”的临时旁路状态，松手或退出设置后自动恢复增强效果。
 */
internal object ReaderImageEnhancePreviewState {
    var holdingOriginal by mutableStateOf(false)
}

internal data class EnhanceShaderPassSpec(
    val shaderSource: String,
    val strength: Float,
    val texelStep: Float,
)

internal fun isGpuImageEnhanceSupported(sdkInt: Int = Build.VERSION.SDK_INT): Boolean =
    sdkInt >= Build.VERSION_CODES.TIRAMISU

internal fun normalizeEnhanceStrength(percent: Int): Float =
    percent.coerceIn(10, 100) / 100f

/**
 * 根据绘制尺寸与原图固有尺寸计算量化后的采样步长，避免缩放微调导致频繁重建 RenderEffect。
 */
internal fun computeEnhanceTexelStep(
    drawnWidth: Float,
    drawnHeight: Float,
    srcWidth: Float,
    srcHeight: Float,
): Float {
    if (!drawnWidth.isFinite() || !drawnHeight.isFinite() ||
        !srcWidth.isFinite() || !srcHeight.isFinite() ||
        drawnWidth <= 0f || drawnHeight <= 0f || srcWidth <= 0f || srcHeight <= 0f
    ) {
        return 1.0f
    }
    val scale = max(drawnWidth / srcWidth, drawnHeight / srcHeight)
    if (scale <= 1.05f) {
        return 1.0f
    }
    val clamped = scale.coerceIn(1.0f, 3.0f)
    return ((clamped * 10f).roundToInt() / 10f).coerceIn(1.0f, 3.0f)
}

/**
 * 为指定增强模式构建多层 AGSL 着色器管线规格，便于与 Android RuntimeShader 解耦测试。
 */
internal fun buildEnhancePassSpecs(
    mode: ReaderImageEnhanceMode,
    strengthPercent: Int,
    drawnWidth: Float,
    drawnHeight: Float,
    srcWidth: Float,
    srcHeight: Float,
    bypass: Boolean = false,
): List<EnhanceShaderPassSpec> {
    if (bypass || mode == ReaderImageEnhanceMode.OFF) {
        return emptyList()
    }
    val strength = normalizeEnhanceStrength(strengthPercent)
    val texelStep = computeEnhanceTexelStep(
        drawnWidth = drawnWidth,
        drawnHeight = drawnHeight,
        srcWidth = srcWidth,
        srcHeight = srcHeight,
    )
    return when (mode) {
        ReaderImageEnhanceMode.OFF -> emptyList()
        ReaderImageEnhanceMode.FSR_UPSCALE -> listOf(
            EnhanceShaderPassSpec(FSR_EASU_AGSL, strength, texelStep),
            EnhanceShaderPassSpec(FSR_RCAS_AGSL, strength, texelStep),
        )
        ReaderImageEnhanceMode.ANIME4K_PRO -> listOf(
            EnhanceShaderPassSpec(ANIME4K_DENOISE_AGSL, strength, texelStep),
            EnhanceShaderPassSpec(ANIME4K_THINLINE_AGSL, strength, texelStep),
            EnhanceShaderPassSpec(FSR_RCAS_AGSL, (strength * 0.72f).coerceIn(0.08f, 1.0f), texelStep),
        )
        ReaderImageEnhanceMode.MANGA_CLEAN -> listOf(
            EnhanceShaderPassSpec(MANGA_CLEAN_AGSL, strength, texelStep),
            EnhanceShaderPassSpec(FSR_RCAS_AGSL, (strength * 0.65f).coerceIn(0.08f, 1.0f), texelStep),
        )
    }
}

/**
 * Pass 1（FSR EASU 方向自适应重建）：沿边缘切线采样拉直斜线锯齿，并用局部 3x3 极值夹紧防振铃。
 */
internal const val FSR_EASU_AGSL = """
uniform shader content;
uniform float strength;
uniform float texelStep;

half4 main(float2 fragCoord) {
    float4 center = float4(content.eval(fragCoord));
    float s = texelStep;

    float3 n = float3(content.eval(fragCoord + float2(0.0, -s)).rgb);
    float3 s0 = float3(content.eval(fragCoord + float2(0.0, s)).rgb);
    float3 w = float3(content.eval(fragCoord + float2(-s, 0.0)).rgb);
    float3 e = float3(content.eval(fragCoord + float2(s, 0.0)).rgb);

    float3 nw = float3(content.eval(fragCoord + float2(-s, -s)).rgb);
    float3 ne = float3(content.eval(fragCoord + float2(s, -s)).rgb);
    float3 sw = float3(content.eval(fragCoord + float2(-s, s)).rgb);
    float3 se = float3(content.eval(fragCoord + float2(s, s)).rgb);

    float3 c = center.rgb;
    float3 lumaCoef = float3(0.299, 0.587, 0.114);
    float nwL = dot(nw, lumaCoef);
    float nL = dot(n, lumaCoef);
    float neL = dot(ne, lumaCoef);
    float wL = dot(w, lumaCoef);
    float eL = dot(e, lumaCoef);
    float swL = dot(sw, lumaCoef);
    float sL = dot(s0, lumaCoef);
    float seL = dot(se, lumaCoef);

    float gx = (neL + 2.0 * eL + seL) - (nwL + 2.0 * wL + swL);
    float gy = (swL + 2.0 * sL + seL) - (nwL + 2.0 * nL + neL);
    float grad = length(float2(gx, gy));
    float2 normalDir = grad > 1e-4 ? (float2(gx, gy) / grad) : float2(1.0, 0.0);
    float2 tangentDir = float2(-normalDir.y, normalDir.x);

    float3 t1 = float3(content.eval(fragCoord + tangentDir * (s * 0.75)).rgb);
    float3 t2 = float3(content.eval(fragCoord - tangentDir * (s * 0.75)).rgb);
    float3 t3 = float3(content.eval(fragCoord + tangentDir * (s * 1.45)).rgb);
    float3 t4 = float3(content.eval(fragCoord - tangentDir * (s * 1.45)).rgb);

    float3 dirRecon = c * 0.42 + (t1 + t2) * 0.21 + (t3 + t4) * 0.08;
    float3 crossAvg = (n + s0 + w + e) * 0.25;

    float edgeFactor = smoothstep(0.03, 0.22, grad);
    float3 recon = mix(mix(c, crossAvg, 0.16), dirRecon, edgeFactor);

    float3 mn = min(min(min(n, s0), min(w, e)), min(min(nw, ne), min(sw, min(se, c))));
    float3 mx = max(max(max(n, s0), max(w, e)), max(max(nw, ne), max(sw, max(se, c))));
    recon = clamp(recon, mn, mx);

    float scaleBoost = clamp(0.45 + (s - 1.0) * 0.35, 0.45, 1.0);
    float blendAmt = mix(0.28, 0.78, strength) * scaleBoost;
    float3 outRgb = mix(c, recon, blendAmt);
    return half4(clamp(outRgb, float3(0.0), float3(center.a)), center.a);
}
"""

/**
 * Pass 2（AMD RCAS 防过冲锐化）：动态限制正负权重极值，避免锐化产生白边与压缩噪点放大。
 */
internal const val FSR_RCAS_AGSL = """
uniform shader content;
uniform float strength;
uniform float texelStep;

half4 main(float2 fragCoord) {
    float4 center = float4(content.eval(fragCoord));
    float s = max(texelStep * 0.85, 0.85);

    float3 n = float3(content.eval(fragCoord + float2(0.0, -s)).rgb);
    float3 s0 = float3(content.eval(fragCoord + float2(0.0, s)).rgb);
    float3 w = float3(content.eval(fragCoord + float2(-s, 0.0)).rgb);
    float3 e = float3(content.eval(fragCoord + float2(s, 0.0)).rgb);
    float3 c = center.rgb;

    float3 mn4 = min(min(n, s0), min(w, e));
    float3 mx4 = max(max(n, s0), max(w, e));

    float3 hitMin = min(mn4, c) / max(4.0 * mx4, float3(1e-4));
    float3 hitMax = (float3(1.0) - max(mx4, c)) / max(4.0 - 4.0 * mn4, float3(1e-4));
    float3 maxAbsW = clamp(min(hitMin, hitMax), float3(0.0), float3(0.20));

    float3 lumaCoef = float3(0.299, 0.587, 0.114);
    float nL = dot(n, lumaCoef);
    float sL = dot(s0, lumaCoef);
    float wL = dot(w, lumaCoef);
    float eL = dot(e, lumaCoef);
    float cL = dot(c, lumaCoef);
    float lumaContrast = max(max(max(nL, sL), max(wL, eL)), cL) - min(min(min(nL, sL), min(wL, eL)), cL);
    float noiseGate = smoothstep(0.015, 0.11, lumaContrast);

    float peak = mix(0.09, 0.185, strength);
    float3 wRcas = -min(maxAbsW, float3(peak)) * noiseGate;
    float3 denom = max(float3(1.0) + 4.0 * wRcas, float3(0.20));
    float3 outRgb = (c + (n + s0 + w + e) * wRcas) / denom;
    return half4(clamp(outRgb, float3(0.0), float3(center.a)), center.a);
}
"""

/**
 * Pass 1（Anime4K 双边去块去蚊噪）：抹平压缩块与平涂色带噪点，完整保留线稿描边。
 */
internal const val ANIME4K_DENOISE_AGSL = """
uniform shader content;
uniform float strength;
uniform float texelStep;

half4 main(float2 fragCoord) {
    float4 center = float4(content.eval(fragCoord));
    float s = max(texelStep * 0.9, 0.9);
    float3 c = center.rgb;

    float invSigma2 = mix(95.0, 26.0, strength);
    float3 acc = c * 1.4;
    float wSum = 1.4;

    float3 s01 = float3(content.eval(fragCoord + float2(0.0, -s)).rgb);
    float3 d01 = s01 - c;
    float w01 = exp(-dot(d01, d01) * invSigma2);
    acc += s01 * w01;
    wSum += w01;

    float3 s02 = float3(content.eval(fragCoord + float2(0.0, s)).rgb);
    float3 d02 = s02 - c;
    float w02 = exp(-dot(d02, d02) * invSigma2);
    acc += s02 * w02;
    wSum += w02;

    float3 s03 = float3(content.eval(fragCoord + float2(-s, 0.0)).rgb);
    float3 d03 = s03 - c;
    float w03 = exp(-dot(d03, d03) * invSigma2);
    acc += s03 * w03;
    wSum += w03;

    float3 s04 = float3(content.eval(fragCoord + float2(s, 0.0)).rgb);
    float3 d04 = s04 - c;
    float w04 = exp(-dot(d04, d04) * invSigma2);
    acc += s04 * w04;
    wSum += w04;

    float3 s05 = float3(content.eval(fragCoord + float2(-s, -s)).rgb);
    float3 d05 = s05 - c;
    float w05 = 0.7 * exp(-dot(d05, d05) * invSigma2);
    acc += s05 * w05;
    wSum += w05;

    float3 s06 = float3(content.eval(fragCoord + float2(s, -s)).rgb);
    float3 d06 = s06 - c;
    float w06 = 0.7 * exp(-dot(d06, d06) * invSigma2);
    acc += s06 * w06;
    wSum += w06;

    float3 s07 = float3(content.eval(fragCoord + float2(-s, s)).rgb);
    float3 d07 = s07 - c;
    float w07 = 0.7 * exp(-dot(d07, d07) * invSigma2);
    acc += s07 * w07;
    wSum += w07;

    float3 s08 = float3(content.eval(fragCoord + float2(s, s)).rgb);
    float3 d08 = s08 - c;
    float w08 = 0.7 * exp(-dot(d08, d08) * invSigma2);
    acc += s08 * w08;
    wSum += w08;

    float3 denoised = acc / max(wSum, 1e-4);
    float3 outRgb = mix(c, denoised, mix(0.45, 0.88, strength));
    return half4(clamp(outRgb, float3(0.0), float3(center.a)), center.a);
}
"""

/**
 * Pass 2（Anime4K 线条收细与色彩微提纯）：沿梯度法线双向收敛虚化描边。
 */
internal const val ANIME4K_THINLINE_AGSL = """
uniform shader content;
uniform float strength;
uniform float texelStep;

half4 main(float2 fragCoord) {
    float4 center = float4(content.eval(fragCoord));
    float s = texelStep;

    float3 n = float3(content.eval(fragCoord + float2(0.0, -s)).rgb);
    float3 s0 = float3(content.eval(fragCoord + float2(0.0, s)).rgb);
    float3 w = float3(content.eval(fragCoord + float2(-s, 0.0)).rgb);
    float3 e = float3(content.eval(fragCoord + float2(s, 0.0)).rgb);

    float3 nw = float3(content.eval(fragCoord + float2(-s, -s)).rgb);
    float3 ne = float3(content.eval(fragCoord + float2(s, -s)).rgb);
    float3 sw = float3(content.eval(fragCoord + float2(-s, s)).rgb);
    float3 se = float3(content.eval(fragCoord + float2(s, s)).rgb);

    float3 c = center.rgb;
    float3 lumaCoef = float3(0.299, 0.587, 0.114);
    float nwL = dot(nw, lumaCoef);
    float nL = dot(n, lumaCoef);
    float neL = dot(ne, lumaCoef);
    float wL = dot(w, lumaCoef);
    float eL = dot(e, lumaCoef);
    float swL = dot(sw, lumaCoef);
    float sL = dot(s0, lumaCoef);
    float seL = dot(se, lumaCoef);

    float gx = (neL + 2.0 * eL + seL) - (nwL + 2.0 * wL + swL);
    float gy = (swL + 2.0 * sL + seL) - (nwL + 2.0 * nL + neL);
    float grad = length(float2(gx, gy));
    float edgeMask = smoothstep(0.035, 0.20, grad);
    float2 dir = grad > 1e-4 ? (float2(gx, gy) / grad) : float2(0.0);

    float3 p1 = float3(content.eval(fragCoord + dir * (s * 0.55)).rgb);
    float3 p2 = float3(content.eval(fragCoord - dir * (s * 0.55)).rgb);
    float3 p3 = float3(content.eval(fragCoord + dir * (s * 1.10)).rgb);
    float3 p4 = float3(content.eval(fragCoord - dir * (s * 1.10)).rgb);

    float3 darkNear = min(min(p1, p2), c);
    float3 darkFar = min(p3, p4);
    float3 darkLine = min(darkNear, mix(darkNear, darkFar, 0.45));
    float3 thinned = mix(c, darkLine, edgeMask * mix(0.28, 0.68, strength));

    // 对非线条区域做轻度自然提纯，抑制旧图发灰观感
    float luma = dot(thinned, lumaCoef);
    float satBoost = 1.0 + (1.0 - edgeMask) * (0.08 * strength);
    float3 outRgb = mix(float3(luma), thinned, satBoost);
    return half4(clamp(outRgb, float3(0.0), float3(center.a)), center.a);
}
"""

/**
 * Pass 1（黑白漫画洗图）：漂白发黄/发灰扫描纸底并压黑墨水，同时依据色度自动保护彩页不失真。
 */
internal const val MANGA_CLEAN_AGSL = """
uniform shader content;
uniform float strength;
uniform float texelStep;

half4 main(float2 fragCoord) {
    float4 center = float4(content.eval(fragCoord));
    float s = texelStep;
    float3 c = center.rgb;

    float3 n = float3(content.eval(fragCoord + float2(0.0, -s)).rgb);
    float3 s0 = float3(content.eval(fragCoord + float2(0.0, s)).rgb);
    float3 w = float3(content.eval(fragCoord + float2(-s, 0.0)).rgb);
    float3 e = float3(content.eval(fragCoord + float2(s, 0.0)).rgb);

    float3 lumaCoef = float3(0.299, 0.587, 0.114);
    float luma = dot(c, lumaCoef);
    float nL = dot(n, lumaCoef);
    float sL = dot(s0, lumaCoef);
    float wL = dot(w, lumaCoef);
    float eL = dot(e, lumaCoef);

    // 高饱和彩页自动降低漂白与去色权重，保护彩色插画
    float chroma = max(max(c.r, c.g), c.b) - min(min(c.r, c.g), c.b);
    float monoWeight = 1.0 - smoothstep(0.06, 0.20, chroma);

    float blackPoint = mix(0.05, 0.18, strength);
    float whitePoint = mix(0.93, 0.80, strength);
    float span = max(whitePoint - blackPoint, 0.25);

    float stretched = clamp((luma - blackPoint) / span, 0.0, 1.0);
    // 网点/文字细部保护：在中等亮度强梯度区域适度缓冲，防止细笔画断裂或网点黏连
    float localGrad = abs(nL - sL) + abs(wL - eL);
    float detailGuard = smoothstep(0.12, 0.45, localGrad) * (1.0 - abs(luma - 0.5) * 2.0);
    float contrastLuma = mix(stretched, luma, clamp(detailGuard * 0.35, 0.0, 0.35));

    // 去泛黄底色，向干净中性黑白靠拢
    float3 cleanMono = mix(c, float3(contrastLuma), 0.82);
    float3 outRgb = mix(c, cleanMono, monoWeight);
    return half4(clamp(outRgb, float3(0.0), float3(center.a)), center.a);
}
"""

@Composable
internal fun rememberImageEnhanceRenderEffect(
    mode: ReaderImageEnhanceMode,
    strengthPercent: Int,
    drawnSize: IntSize,
    intrinsicSize: Size,
    bypass: Boolean = false,
): RenderEffect? {
    if (bypass || mode == ReaderImageEnhanceMode.OFF || !isGpuImageEnhanceSupported()) {
        return null
    }
    return rememberGpuRenderEffectApi33(
        mode = mode,
        strengthPercent = strengthPercent,
        drawnSize = drawnSize,
        intrinsicSize = intrinsicSize,
    )
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun rememberGpuRenderEffectApi33(
    mode: ReaderImageEnhanceMode,
    strengthPercent: Int,
    drawnSize: IntSize,
    intrinsicSize: Size,
): RenderEffect? {
    val srcW = if (intrinsicSize.isSpecified) intrinsicSize.width else 0f
    val srcH = if (intrinsicSize.isSpecified) intrinsicSize.height else 0f
    val passSpecs = buildEnhancePassSpecs(
        mode = mode,
        strengthPercent = strengthPercent,
        drawnWidth = drawnSize.width.toFloat(),
        drawnHeight = drawnSize.height.toFloat(),
        srcWidth = srcW,
        srcHeight = srcH,
    )
    if (passSpecs.isEmpty()) return null

    // 仅在切换增强模式时重编对应管线的 RuntimeShader，调强度滑条或缩放时只刷新 uniforms。
    val shaders = remember(mode) {
        runCatching {
            passSpecs.map { spec -> RuntimeShader(spec.shaderSource) }
        }.getOrNull()
    } ?: return null
    if (shaders.size != passSpecs.size) return null

    return remember(shaders, passSpecs) {
        runCatching {
            shaders.forEachIndexed { index, shader ->
                val spec = passSpecs[index]
                shader.setFloatUniform("strength", spec.strength)
                shader.setFloatUniform("texelStep", spec.texelStep)
            }
            var chain = AndroidRenderEffect.createRuntimeShaderEffect(shaders[0], "content")
            for (i in 1 until shaders.size) {
                val next = AndroidRenderEffect.createRuntimeShaderEffect(shaders[i], "content")
                chain = AndroidRenderEffect.createChainEffect(next, chain)
            }
            chain.asComposeRenderEffect()
        }.getOrNull()
    }
}
