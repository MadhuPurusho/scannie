package org.paperleaf.notes;

/** Geometry and contrast operations on small image buffers. */
final class Paper {
    // Each offset points to x. The following element is y. Corners run clockwise.
    static final int TOP_LEFT = 0;
    static final int TOP_RIGHT = 2;
    static final int BOTTOM_RIGHT = 4;
    static final int BOTTOM_LEFT = 6;

    private Paper() {}

    static float[] full() {
        return new float[] {0, 0, 1, 0, 1, 1, 0, 1};
    }

    static int light(int color) {
        int red = (color >> 16) & 255;
        int green = (color >> 8) & 255;
        int blue = color & 255;
        return (3 * red + 6 * green + blue) / 10;
    }

    // All four turns must be clockwise and far enough from a straight line.
    static boolean valid(float[] corners) {
        for (int start = 0; start < 8; start += 2) {
            int middle = (start + 2) % 8;
            int end = (start + 4) % 8;
            float firstX = corners[middle] - corners[start];
            float firstY = corners[middle + 1] - corners[start + 1];
            float secondX = corners[end] - corners[start];
            float secondY = corners[end + 1] - corners[start + 1];
            float crossProduct = firstX * secondY - firstY * secondX;
            if (crossProduct < 0.015) {
                return false;
            }
        }
        return true;
    }

    /** Consumes the thumbnail pixels and returns normalized (x, y) pairs. */
    static float[] detect(int[] pixels, int width, int height) {
        int threshold = grayscaleAndThreshold(pixels, width * height);
        // Flood fill marks visited pixels, so retain the intensities for edge fitting.
        int[] gray = pixels.clone();
        float[] corners = findPage(pixels, width, height, threshold);

        refineSide(corners, gray, width, height, true);
        refineSide(corners, gray, width, height, false);
        refineEnd(corners, gray, width, height, true);
        refineEnd(corners, gray, width, height, false);
        return corners;
    }

    // Otsu's method separates the dark desk from the brighter paper.
    private static int grayscaleAndThreshold(int[] pixels, int pixelCount) {
        int[] histogram = new int[256];
        int total = 0;
        for (int i = 0; i < pixelCount; i++) {
            int brightness = light(pixels[i]);
            pixels[i] = brightness;
            histogram[brightness]++;
            total += brightness;
        }

        double bestScore = 0;
        int threshold = 0;
        int darkCount = 0;
        int darkSum = 0;
        for (int i = 0; i < 255; i++) {
            darkCount += histogram[i];
            darkSum += histogram[i] * i;
            if (darkCount == 0 || darkCount == pixelCount) {
                continue;
            }
            double meanDifference =
                    (double) darkSum / darkCount
                            - (double) (total - darkSum) / (pixelCount - darkCount);
            double score = meanDifference * meanDifference * darkCount * (pixelCount - darkCount);
            if (score > bestScore) {
                bestScore = score;
                threshold = i;
            }
        }
        return threshold;
    }

    private static float[] findPage(int[] pixels, int width, int height, int threshold) {
        int n = width * height;
        int[] queue = new int[n];
        int[] directions = {1, -1, width, -width};
        float[] result = full();
        int largest = n / 7;
        for (int i = 0; i < n; i++) {
            if (pixels[i] <= threshold) {
                continue;
            }
            int size = floodFill(pixels, width, threshold, i, queue, directions);
            if (size <= largest) {
                continue;
            }
            largest = size;
            result = fitCorners(queue, size, width, height, result);
        }
        return result;
    }

    private static int floodFill(
            int[] pixels, int width, int threshold, int seed, int[] queue, int[] directions) {
        int size = 1;
        queue[0] = seed;
        pixels[seed] = 0;
        for (int head = 0; head < size; head++) {
            for (int direction : directions) {
                int neighbor = queue[head] + direction;
                if (neighbor >= 0
                        && neighbor < pixels.length
                        && pixels[neighbor] > threshold
                        && Math.abs(neighbor % width - queue[head] % width) <= 1) {
                    pixels[neighbor] = 0;
                    queue[size++] = neighbor;
                }
            }
        }
        return size;
    }

    // Try several rotations and keep the largest valid inscribed quadrilateral.
    private static float[] fitCorners(
            int[] queue, int size, int width, int height, float[] result) {
        double largestArea = 0;
        for (int angle = -40; angle <= 40; angle += 10) {
            double radians = Math.toRadians(angle);
            double cosine = Math.cos(radians);
            double sine = Math.sin(radians);
            double[] extremes = {-1e6, -1e6, -1e6, -1e6};
            float[] corners = new float[8];
            for (int index = 0; index < size; index++) {
                int x = queue[index] % width;
                int y = queue[index] / width;
                double rotatedX = x * cosine + y * sine;
                double rotatedY = y * cosine - x * sine;
                for (int corner = 0; corner < 4; corner++) {
                    double projection =
                            (corner == 0 || corner == 3 ? -rotatedX : rotatedX)
                                    + (corner < 2 ? -rotatedY : rotatedY);
                    if (projection > extremes[corner]) {
                        extremes[corner] = projection;
                        corners[corner * 2] = (float) x / (width - 1);
                        corners[corner * 2 + 1] = (float) y / (height - 1);
                    }
                }
            }
            double twiceArea = signedDoubleArea(corners);
            if (twiceArea > largestArea && valid(corners)) {
                largestArea = twiceArea;
                result = corners;
            }
        }
        return result;
    }

    private static double signedDoubleArea(float[] corners) {
        double sum = 0;
        for (int index = 0; index < corners.length; index += 2) {
            int next = (index + 2) % corners.length;
            sum += corners[index] * corners[next + 1] - corners[index + 1] * corners[next];
        }
        return sum;
    }

    // A bound notebook can be one bright component. When a side runs into the
    // frame, look for a long paper boundary or a shadow valley at the binding.
    private static void refineSide(
            float[] corners, int[] gray, int width, int height, boolean left) {
        int topCorner = left ? TOP_LEFT : TOP_RIGHT;
        int bottomCorner = left ? BOTTOM_LEFT : BOTTOM_RIGHT;
        int inward = left ? 1 : -1;
        if (Math.min(
                        left ? corners[topCorner] : 1 - corners[topCorner],
                        left ? corners[bottomCorner] : 1 - corners[bottomCorner])
                > 0.035f) {
            return;
        }
        int top = Math.round(corners[topCorner + 1] * (height - 1));
        int bottom = Math.round(corners[bottomCorner + 1] * (height - 1));
        int span = bottom - top;
        if (span < height * 0.42
                || width < 64
                || Math.abs(corners[topCorner] - corners[bottomCorner]) > 0.34) {
            return;
        }
        int radius = Math.max(4, width / 32);
        int bestX = 0;
        int bestDrift = 0;
        double bestScore = 0;
        for (int drift = -width / 6; drift <= width / 6; drift += 2) {
            for (int midpoint = 3; midpoint < width * 0.32; midpoint++) {
                int score = 0;
                int hits = 0;
                for (int sample = 4; sample < 60; sample++) {
                    int offset = midpoint + Math.round(drift * (sample - 32) / 64f);
                    if (offset < 2 || offset >= width / 3) {
                        continue;
                    }
                    int pixel =
                            (top + span * sample / 64) * width
                                    + (left ? offset : width - 1 - offset);
                    int inner = gray[pixel + inward * radius];
                    int outer = gray[pixel - inward * Math.min(offset, radius)];
                    if (inner < 95) {
                        continue;
                    }
                    int step = gray[pixel + inward * 2] - gray[pixel - inward * 2];
                    int valley = Math.min(inner, outer) - gray[pixel];
                    int edge = Math.min(step, inner - outer);
                    int fold =
                            Math.min(
                                    valley,
                                    Math.abs(step)
                                            + Math.abs(gray[pixel] - gray[pixel + inward * 2]));
                    int reverse = outer > 135 ? Math.min(-step, outer - inner) : 0;
                    int strength = Math.max(reverse, Math.max(edge, fold));
                    if (strength >= 12) {
                        hits++;
                        score += Math.min(strength, 55);
                    }
                }
                double rank = score * (double) hits;
                if (hits >= 34 && rank > bestScore) {
                    bestScore = rank;
                    bestX = midpoint;
                    bestDrift = drift;
                }
            }
        }
        if (bestScore == 0) {
            return;
        }
        float topOffset = (bestX - bestDrift * 0.5f) / (width - 1);
        float bottomOffset = (bestX + bestDrift * 0.5f) / (width - 1);
        float[] candidate = corners.clone();
        candidate[topCorner] = Math.max(0, Math.min(1, left ? topOffset : 1 - topOffset));
        candidate[bottomCorner] = Math.max(0, Math.min(1, left ? bottomOffset : 1 - bottomOffset));
        // Follow the visible paper just inside the fitted side at each end.
        for (int corner : new int[] {topCorner, bottomCorner}) {
            int step = corner == topCorner ? 1 : -1;
            int x = Math.round(candidate[corner] * (width - 1)) + inward * radius;
            int y = Math.round(candidate[corner + 1] * (height - 1));
            int end = Math.min(height / 10, span / 6);
            for (int distance = 0; distance < end; distance++) {
                int row = y + step * distance;
                if (row < 0 || row >= height) {
                    break;
                }
                int pixel = row * width + x;
                if (gray[pixel] > 120 && gray[pixel + inward * 2] > 120) {
                    candidate[corner + 1] = (float) row / (height - 1);
                    break;
                }
            }
        }
        if (valid(candidate)) {
            System.arraycopy(candidate, 0, corners, 0, 8);
        }
    }

    // Ignore desk fragments at a corner unless the boundary continues across the sheet.
    private static void refineEnd(float[] corners, int[] gray, int width, int height, boolean top) {
        int leftCorner = top ? TOP_LEFT : BOTTOM_LEFT;
        int rightCorner = top ? TOP_RIGHT : BOTTOM_RIGHT;
        int inward = top ? 1 : -1;
        int left = Math.round(corners[leftCorner] * (width - 1));
        int right = Math.round(corners[rightCorner] * (width - 1));
        int initialLeftY = Math.round(corners[leftCorner + 1] * (height - 1));
        int initialRightY = Math.round(corners[rightCorner + 1] * (height - 1));
        if (right - left < width * 0.4
                || Math.abs(initialRightY - initialLeftY) > height * 0.22
                || height < 64) {
            return;
        }
        int bestScore = 0;
        int bestLeftY = initialLeftY;
        int bestRightY = initialRightY;
        for (int leftY = Math.max(2, initialLeftY - height / 12);
                leftY <= Math.min(height - 3, initialLeftY + height / 12);
                leftY++) {
            for (int rightY = Math.max(2, initialRightY - height / 12);
                    rightY <= Math.min(height - 3, initialRightY + height / 12);
                    rightY++) {
                int score = 0;
                int hits = 0;
                for (int sample = 3; sample < 46; sample++) {
                    int sampleY = (leftY * (48 - sample) + rightY * sample + 24) / 48;
                    int sampleX = left + (right - left) * sample / 48;
                    int pixel = sampleY * width + sampleX;
                    int inside = gray[pixel + inward * 2 * width];
                    int outside = gray[pixel - inward * 2 * width];
                    if (inside > 110 && inside - outside > 45) {
                        int contrast = gray[pixel + inward * width] - gray[pixel - inward * width];
                        score +=
                                Math.min(80, inside - outside)
                                        + Math.min(50, Math.max(0, contrast));
                        hits++;
                    }
                }
                if (hits >= 28 && score > bestScore) {
                    bestScore = score;
                    bestLeftY = leftY;
                    bestRightY = rightY;
                }
            }
        }
        if (bestScore == 0) {
            return;
        }
        float[] candidate = corners.clone();
        candidate[leftCorner + 1] = (float) bestLeftY / (height - 1);
        candidate[rightCorner + 1] = (float) bestRightY / (height - 1);
        // A curled binding may turn away from the fitted straight edge.
        for (int corner : new int[] {leftCorner, rightCorner}) {
            int x =
                    Math.round(candidate[corner] * (width - 1))
                            + (corner == leftCorner ? 1 : -1) * Math.max(1, (right - left) / 32);
            int y = Math.round(candidate[corner + 1] * (height - 1));
            for (int distance = 0; distance < height / 18; distance++) {
                int row = y + inward * distance;
                if (row < 0 || row >= height) {
                    break;
                }
                if (gray[row * width + x] > 105) {
                    candidate[corner + 1] = (float) row / (height - 1);
                    break;
                }
            }
        }
        if (valid(candidate)) {
            System.arraycopy(candidate, 0, corners, 0, 8);
        }
    }

    // Estimate local illumination on a coarse grid, interpolating between cells.
    static void clean(int[] pixels, int width, int height, boolean grayscale) {
        int step = Math.max(12, Math.max(width, height) / 32);
        int columns = (width + step - 1) / step;
        int rows = (height + step - 1) / step;
        float[] background = estimateLighting(pixels, width, height, step, columns, rows);

        for (int y = 0; y < height; y++) {
            float fractionY = Math.max(0, Math.min(rows - 1, (float) y / step - 0.5f));
            int top = (int) fractionY * columns;
            int bottom = Math.min(top + columns, background.length - columns);
            fractionY -= (int) fractionY;
            for (int x = 0; x < width; x++) {
                float fractionX = Math.max(0, Math.min(columns - 1, (float) x / step - 0.5f));
                int left = (int) fractionX;
                int right = Math.min(columns - 1, left + 1);
                fractionX -= left;
                float upper =
                        (1 - fractionX) * background[top + left]
                                + fractionX * background[top + right];
                float lower =
                        (1 - fractionX) * background[bottom + left]
                                + fractionX * background[bottom + right];
                float white = (1 - fractionY) * upper + fractionY * lower;

                int pixel = y * width + x;
                pixels[pixel] = adjustColor(pixels[pixel], white, grayscale);
            }
        }
    }

    private static float[] estimateLighting(
            int[] pixels, int width, int height, int step, int columns, int rows) {
        float[] background = new float[columns * rows];
        int[] weights = new int[background.length];
        // Bright pixels carry more weight so dark strokes have less effect on the paper estimate.
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int cell = (y / step) * columns + x / step;
                int brightness = light(pixels[y * width + x]);
                background[cell] += brightness * brightness;
                weights[cell] += brightness;
            }
        }
        for (int cell = 0; cell < background.length; cell++) {
            float average = background[cell] / Math.max(1, weights[cell]);
            background[cell] = Math.max(130, average);
        }
        return background;
    }

    private static int adjustColor(int color, float white, boolean grayscale) {
        if (grayscale) {
            color = light(color) * 0x010101;
        }

        int contrast = grayscale ? 390 : 310;
        int result = 0xff000000;
        for (int shift = 0; shift <= 16; shift += 8) {
            int channel = (color >> shift) & 255;
            int adjusted = (int) (260 + (channel - white) * contrast / white);
            result |= Math.max(0, Math.min(255, adjusted)) << shift;
        }
        return result;
    }
}
