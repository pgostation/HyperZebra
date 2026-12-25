/* The module of the example extension example.textkit: pure computation, no imports (HyperZebra refuses a module that
 * imports anything). Built by build-module.sh into ../example.textkit/module.wasm.
 *
 * moduleCall("gcd", a, b)            numbers in, a number out
 * moduleText("reverse", text)        the extension API's text convention: HyperZebra calls hz_alloc(length), writes the
 *                                    text's UTF-8 there, calls reverse(address, length); the function gives the address of
 *                                    its answer and hz_result_length() its length in bytes. */
static unsigned char heap[65536];
static int top = 0, result_length = 0;

__attribute__((export_name("hz_alloc"))) int hz_alloc(int size) {
	if (size < 1) size = 1;
	if (top + size > (int) sizeof heap) top = 0; /* (a ring: each call's text is used at once) */
	int at = top;
	top += (size + 7) & ~7;
	return (int) (heap + at);
}
__attribute__((export_name("hz_result_length"))) int hz_result_length(void) { return result_length; }

__attribute__((export_name("gcd"))) double gcd(double a, double b) {
	long long x = (long long) (a < 0 ? -a : a), y = (long long) (b < 0 ? -b : b);
	while (y) { long long t = x % y; x = y; y = t; }
	return (double) x;
}

/* the text backwards by characters (UTF-8 sequences kept whole) */
__attribute__((export_name("reverse"))) int reverse(int address, int length) {
	const unsigned char *in = (const unsigned char *) address;
	unsigned char *out = (unsigned char *) hz_alloc(length);
	int o = length;
	for (int i = 0; i < length; ) {
		int n = in[i] < 0x80 ? 1 : in[i] < 0xE0 ? 2 : in[i] < 0xF0 ? 3 : 4;
		if (i + n > length) n = length - i;
		o -= n;
		for (int k = 0; k < n; k++) out[o + k] = in[i + k];
		i += n;
	}
	result_length = length;
	return (int) out;
}
