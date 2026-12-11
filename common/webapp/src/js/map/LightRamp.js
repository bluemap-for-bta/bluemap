/*
 * This file is part of BlueMap for BTA, an unofficial fork of BlueMap, licensed under the MIT License (MIT).
 *
 * Copyright (c) 2026 BlueMap for BTA contributors
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in
 * all copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
 * THE SOFTWARE.
 */

/**
 * GLSL for BTA's brightness ramp (WorldTypeOverworld.createLightRamp), shared by the hires and lowres fragment shaders:
 * light 15 gives 1.0, light 0 gives `ambient`, with BTA's curve in between instead of a straight line.
 * `ambient` is the map's `ambient-light` setting (uniform ambientLight, set from the map's data in MapViewer).
 */
// language=GLSL
export const LIGHT_RAMP_GLSL = `
float lightRamp(float light, float ambient) {
	float f = 1.0 - clamp(light, 0.0, 15.0) / 15.0;
	return (1.0 - f) / (f * 3.0 + 1.0) * (1.0 - ambient) + ambient;
}
`;
