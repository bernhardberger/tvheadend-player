/*
 * BSD 3-Clause License
 *
 * Copyright (c) 2025 Qualcomm Innovation Center, Inc.
 * All rights reserved.
 *
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions are met:
 *
 * 1. Redistributions of source code must retain the above copyright notice, this
 *    list of conditions and the following disclaimer.
 *
 * 2. Redistributions in binary form must reproduce the above copyright notice,
 *    this list of conditions and the following disclaimer in the documentation
 *    and/or other materials provided with the distribution.
 *
 * 3. Neither the name of the copyright holder nor the names of its
 *    contributors may be used to endorse or promote products derived from
 *    this software without specific prior written permission.
 *
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS"
 * AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE
 * IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE
 * DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE
 * FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL
 * DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR
 * SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER
 * CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY,
 * OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE
 * OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
 */

// GSR 1 RGBA with edge direction enabled, a soft edge threshold, and adjustable strength.
uniform vec2 uSize;
uniform float uStrength;
uniform mediump sampler2D uTex;
out vec4 outColor;

float fastLanczos2(float x) {
  float wA = x - 4.0;
  float wB = x * wA - wA;
  wA *= wA;
  return wB * wA;
}

vec2 weightY(float dx, float dy, float c, vec3 data) {
  float edgeDis = dx * data.z + dy * data.y;
  float x = dx * dx + dy * dy + edgeDis * edgeDis * (clamp(c * c * data.x, 0.0, 1.0) * 0.7 - 1.0);
  float w = fastLanczos2(x);
  return vec2(w, w * c);
}

vec2 edgeDirection(vec4 left, vec4 right) {
  float RxLz = right.x - left.z;
  float RwLy = right.w - left.y;
  vec2 delta = vec2(RxLz + RwLy, RxLz - RwLy);
  return delta * inversesqrt(dot(delta, delta) + 3.075740e-05);
}

void main() {
  vec2 rcp = 1.0 / uSize;
  vec3 color = textureLod(uTex, vTex, 0.0).rgb;
  vec2 imgCoord = vTex * uSize + vec2(-0.5, 0.5);
  vec2 imgCoordPixel = floor(imgCoord);
  vec2 coord = imgCoordPixel * rcp;
  vec2 pl = imgCoord - imgCoordPixel;
  vec4 left = textureGather(uTex, coord, 1);
  float edgeVote = abs(left.z - left.y) + abs(color.g - left.y) + abs(color.g - left.z);
  if (edgeVote > 4.0 / 255.0) {
    coord.x += rcp.x;
    vec4 right = textureGather(uTex, coord + vec2(rcp.x, 0.0), 1);
    vec4 upDown;
    upDown.xy = textureGather(uTex, coord + vec2(0.0, -rcp.y), 1).wz;
    upDown.zw = textureGather(uTex, coord + vec2(0.0, rcp.y), 1).yx;
    float mean = (left.y + left.z + right.x + right.w) * 0.25;
    left -= vec4(mean);
    right -= vec4(mean);
    upDown -= vec4(mean);
    float sum = dot(abs(left) + abs(right) + abs(upDown), vec4(1.0));
    float sumMean = min(10.14185 / max(sum, 0.00001), 240.0);
    vec3 std = vec3(sumMean * sumMean, edgeDirection(left, right));
    vec2 aWY = weightY(pl.x, pl.y + 1.0, upDown.x, std);
    aWY += weightY(pl.x - 1.0, pl.y + 1.0, upDown.y, std);
    aWY += weightY(pl.x - 1.0, pl.y - 2.0, upDown.z, std);
    aWY += weightY(pl.x, pl.y - 2.0, upDown.w, std);
    aWY += weightY(pl.x + 1.0, pl.y - 1.0, left.x, std);
    aWY += weightY(pl.x, pl.y - 1.0, left.y, std);
    aWY += weightY(pl.x, pl.y, left.z, std);
    aWY += weightY(pl.x + 1.0, pl.y, left.w, std);
    aWY += weightY(pl.x - 1.0, pl.y - 1.0, right.x, std);
    aWY += weightY(pl.x - 2.0, pl.y - 1.0, right.y, std);
    aWY += weightY(pl.x - 2.0, pl.y, right.z, std);
    aWY += weightY(pl.x - 1.0, pl.y, right.w, std);
    float baseY = color.g - mean;
    float finalY = abs(aWY.x) > 0.00001 ? aWY.y / aWY.x : baseY;
    float maxY = max(max(left.y, left.z), max(right.x, right.w));
    float minY = min(min(left.y, left.z), min(right.x, right.w));
    finalY = clamp(uStrength * finalY, minY, maxY);
    float fade = clamp((edgeVote - 4.0 / 255.0) * 255.0 / 16.0, 0.0, 1.0);
    float deltaY = clamp(finalY - baseY, -23.0 / 255.0, 23.0 / 255.0) * fade;
    color = clamp(color + deltaY, 0.0, 1.0);
  }
  outColor = vec4(color, 1.0);
}
