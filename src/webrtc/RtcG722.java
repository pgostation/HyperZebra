/**
 * G.722 at 64 kbit/s (ITU-T G.722, 1988: its patents are over), written from the Recommendation: 16 kHz speech as two halves of
 * 8 kHz, each an adaptive differential code (6 bits for the low one, 2 for the high one), a byte for every two samples. The
 * wide-band voice every browser speaks beside Opus, so the desktop needs no library for a call. The tables are the
 * Recommendation's. An object is one direction of one voice.
 */
final class RtcG722 {
	private static final int[] Q6 = {0, 35, 72, 110, 150, 190, 233, 276, 323, 370, 422, 473, 530, 587, 650, 714, 786, 858, 940, 1023, 1121, 1219, 1339, 1458, 1612, 1765, 1980, 2195, 2557, 2919, 0, 0};
	private static final int[] ILN = {0, 63, 62, 31, 30, 29, 28, 27, 26, 25, 24, 23, 22, 21, 20, 19, 18, 17, 16, 15, 14, 13, 12, 11, 10, 9, 8, 7, 6, 5, 4, 0};
	private static final int[] ILP = {0, 61, 60, 59, 58, 57, 56, 55, 54, 53, 52, 51, 50, 49, 48, 47, 46, 45, 44, 43, 42, 41, 40, 39, 38, 37, 36, 35, 34, 33, 32, 0};
	private static final int[] WL = {-60, -30, 58, 172, 334, 538, 1198, 3042};
	private static final int[] RL42 = {0, 7, 6, 5, 4, 3, 2, 1, 7, 6, 5, 4, 3, 2, 1, 0};
	private static final int[] ILB = {2048, 2093, 2139, 2186, 2233, 2282, 2332, 2383, 2435, 2489, 2543, 2599, 2656, 2714, 2774, 2834, 2896, 2960, 3025, 3091, 3158, 3228, 3298, 3371, 3444, 3520, 3597, 3676, 3756, 3838, 3922, 4008};
	private static final int[] QM4 = {0, -20456, -12896, -8968, -6288, -4240, -2584, -1200, 20456, 12896, 8968, 6288, 4240, 2584, 1200, 0};
	private static final int[] QM2 = {-7408, -1616, 7408, 1616};
	private static final int[] QM6 = {-136, -136, -136, -136, -24808, -21904, -19008, -16704, -14984, -13512, -12280, -11192, -10232, -9360, -8576, -7856, -7192, -6576, -6000, -5456, -4944, -4464, -4008, -3576, -3168, -2776, -2400, -2032, -1688, -1360, -1040, -728,
		24808, 21904, 19008, 16704, 14984, 13512, 12280, 11192, 10232, 9360, 8576, 7856, 7192, 6576, 6000, 5456, 4944, 4464, 4008, 3576, 3168, 2776, 2400, 2032, 1688, 1360, 1040, 728, 432, 136, -432, -136};
	private static final int[] QMF = {3, -11, 12, 32, -210, 951, 3876, -805, 362, -156, 53, -11};
	private static final int[] IHN = {0, 1, 0}, IHP = {0, 3, 2}, WH = {0, -214, 798}, RH2 = {2, 1, 2, 1};

	private static int sat(int v) { return v > 32767 ? 32767 : v < -32768 ? -32768 : v; }

	/** one of the two halves: its adaptive quantizer and predictor */
	private static final class Band {
		int s, sp, sz, nb, det;
		final int[] r = new int[3], a = new int[3], p = new int[3], d = new int[7], b = new int[7];
		Band(int det) { this.det = det; }
		/** the prediction of the next sample from the quantized difference dq (the Recommendation's block 4) */
		void predict(int dq) {
			d[0] = dq;
			r[0] = sat(s + dq);
			p[0] = sat(sz + dq);
			int s0 = p[0] >> 15, s1 = p[1] >> 15, s2 = p[2] >> 15;
			int w1 = sat(a[1] << 2), w2 = s0 == s1 ? -w1 : w1;
			if (w2 > 32767) w2 = 32767;
			int w3 = (w2 >> 7) + (s0 == s2 ? 128 : -128) + (a[2] * 32512 >> 15);
			int a2 = Math.max(-12288, Math.min(12288, w3));
			int limit = sat(15360 - a2), a1 = sat((s0 == s1 ? 192 : -192) + (a[1] * 32640 >> 15));
			a1 = Math.max(-limit, Math.min(limit, a1));
			int step = dq == 0 ? 0 : 128, sign = dq >> 15;
			for (int i = 6; i > 0; i--) {
				b[i] = sat((d[i] >> 15 == sign ? step : -step) + (b[i] * 32640 >> 15));
			}
			for (int i = 6; i > 0; i--) d[i] = d[i - 1];
			r[2] = r[1]; r[1] = r[0];
			p[2] = p[1]; p[1] = p[0];
			a[2] = a2; a[1] = a1;
			sp = sat((a[1] * sat(r[1] + r[1]) >> 15) + (a[2] * sat(r[2] + r[2]) >> 15));
			int z = 0;
			for (int i = 6; i > 0; i--) z += b[i] * sat(d[i] + d[i]) >> 15;
			sz = sat(z);
			s = sat(sp + sz);
		}
		void scale(int weight, int most, int shift) {
			nb = Math.max(0, Math.min(most, (nb * 127 >> 7) + weight));
			int w = shift - (nb >> 11), v = ILB[nb >> 6 & 31];
			det = (w < 0 ? v << -w : v >> w) << 2;
		}
	}
	private final Band low = new Band(32), high = new Band(8);
	private final int[] x = new int[24];

	/** samples (an even number) → a byte for each two */
	byte[] encode(short[] in, int from, int count) {
		byte[] out = new byte[count / 2];
		for (int k = 0; k < out.length; k++) {
			System.arraycopy(x, 2, x, 0, 22);
			x[22] = in[from + 2 * k]; x[23] = in[from + 2 * k + 1];
			int odd = 0, even = 0;
			for (int i = 0; i < 12; i++) { odd += x[2 * i] * QMF[i]; even += x[2 * i + 1] * QMF[11 - i]; }
			int xl = even + odd >> 14, xh = even - odd >> 14;

			int e = sat(xl - low.s), w = e >= 0 ? e : -(e + 1), i = 1;
			while (i < 30 && w >= Q6[i] * low.det >> 12) i++;
			int il = e < 0 ? ILN[i] : ILP[i], four = il >> 2;
			int dl = low.det * QM4[four] >> 15;
			low.scale(WL[RL42[four]], 18432, 8);
			low.predict(dl);

			e = sat(xh - high.s);
			w = e >= 0 ? e : -(e + 1);
			int m = w >= 564 * high.det >> 12 ? 2 : 1, ih = e < 0 ? IHN[m] : IHP[m];
			int dh = high.det * QM2[ih] >> 15;
			high.scale(WH[RH2[ih]], 22528, 10);
			high.predict(dh);
			out[k] = (byte) (ih << 6 | il);
		}
		return out;
	}

	/** a byte → two samples */
	short[] decode(byte[] in, int from, int count) {
		short[] out = new short[2 * count];
		for (int k = 0; k < count; k++) {
			int code = in[from + k], six = code & 63, ih = code >> 6 & 3, four = six >> 2;
			int rl = Math.max(-16384, Math.min(16383, low.s + (low.det * QM6[six] >> 15)));
			int dl = low.det * QM4[four] >> 15;
			low.scale(WL[RL42[four]], 18432, 8);
			low.predict(dl);
			int dh = high.det * QM2[ih] >> 15, rh = Math.max(-16384, Math.min(16383, dh + high.s));
			high.scale(WH[RH2[ih]], 22528, 10);
			high.predict(dh);
			System.arraycopy(x, 2, x, 0, 22);
			x[22] = rl + rh; x[23] = rl - rh;
			int a = 0, b = 0;
			for (int i = 0; i < 12; i++) { b += x[2 * i] * QMF[i]; a += x[2 * i + 1] * QMF[11 - i]; }
			out[2 * k] = (short) sat(a >> 11); out[2 * k + 1] = (short) sat(b >> 11);
		}
		return out;
	}

	// ---------------------------------------------------------------- G.711 mu-law, for a side that has no G.722

	static byte muLaw(int v) {
		int sign = v < 0 ? 0x80 : 0, m = Math.min(32635, Math.abs(v)) + 132, e = 7;
		while (e > 0 && (m & 0x4000 >> 7 - e) == 0) e--;
		return (byte) ~(sign | e << 4 | m >> e + 3 & 15);
	}
	static int muLaw(byte c) {
		int u = ~c, m = ((u & 15) << 3) + 132 << (u >> 4 & 7);
		return (u & 0x80) != 0 ? 132 - m : m - 132;
	}
}
