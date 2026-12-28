// Generate a 6-digit RFC 6238 TOTP code (HMAC-SHA1, 30s period) from the Base32 secret MAESTRO_TOTP_SECRET
// and expose it in output.totpCode. Pure JavaScript (no external dependencies or browser APIs).

function sleep(ms) {
    var start = Date.now();
    while (Date.now() - start < ms) {
        // Synchronous wait for Maestro's JS engine
    }
}

function base32Decode(secret) {
    var alphabet = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ234567';
    var cleaned = String(secret).replace(/[\s=-]+/g, '').toUpperCase();
    if (cleaned.length === 0) {
        throw 'Fatal: MAESTRO_TOTP_SECRET is empty';
    }

    var bytes = [];
    var bits = 0;
    var value = 0;
    for (var i = 0; i < cleaned.length; i++) {
        var idx = alphabet.indexOf(cleaned.charAt(i));
        if (idx === -1) {
            throw 'Fatal: MAESTRO_TOTP_SECRET contains an invalid Base32 character';
        }
        value = (value << 5) | idx;
        bits += 5;
        if (bits >= 8) {
            bits -= 8;
            bytes.push((value >>> bits) & 0xff);
        }
    }
    return bytes;
}

function rotl(n, s) {
    return ((n << s) | (n >>> (32 - s))) >>> 0;
}

function sha1(messageBytes) {
    var bytes = messageBytes.slice();
    var bitLenHi = Math.floor((bytes.length * 8) / 0x100000000);
    var bitLenLo = (bytes.length * 8) >>> 0;

    bytes.push(0x80);
    while ((bytes.length % 64) !== 56) {
        bytes.push(0x00);
    }
    bytes.push((bitLenHi >>> 24) & 0xff);
    bytes.push((bitLenHi >>> 16) & 0xff);
    bytes.push((bitLenHi >>> 8) & 0xff);
    bytes.push(bitLenHi & 0xff);
    bytes.push((bitLenLo >>> 24) & 0xff);
    bytes.push((bitLenLo >>> 16) & 0xff);
    bytes.push((bitLenLo >>> 8) & 0xff);
    bytes.push(bitLenLo & 0xff);

    var h0 = 0x67452301;
    var h1 = 0xefcdab89;
    var h2 = 0x98badcfe;
    var h3 = 0x10325476;
    var h4 = 0xc3d2e1f0;
    var w = new Array(80);

    for (var offset = 0; offset < bytes.length; offset += 64) {
        var i;
        for (i = 0; i < 16; i++) {
            var j = offset + i * 4;
            w[i] = ((bytes[j] << 24) | (bytes[j + 1] << 16) | (bytes[j + 2] << 8) | bytes[j + 3]) >>> 0;
        }
        for (i = 16; i < 80; i++) {
            w[i] = rotl(w[i - 3] ^ w[i - 8] ^ w[i - 14] ^ w[i - 16], 1);
        }

        var a = h0;
        var b = h1;
        var c = h2;
        var d = h3;
        var e = h4;

        for (i = 0; i < 80; i++) {
            var f, k;
            if (i < 20) {
                f = ((b & c) | ((~b) & d)) >>> 0;
                k = 0x5a827999;
            } else if (i < 40) {
                f = (b ^ c ^ d) >>> 0;
                k = 0x6ed9eba1;
            } else if (i < 60) {
                f = ((b & c) | (b & d) | (c & d)) >>> 0;
                k = 0x8f1bbcdc;
            } else {
                f = (b ^ c ^ d) >>> 0;
                k = 0xca62c1d6;
            }
            var temp = (rotl(a, 5) + f + e + k + w[i]) >>> 0;
            e = d;
            d = c;
            c = rotl(b, 30);
            b = a;
            a = temp;
        }

        h0 = (h0 + a) >>> 0;
        h1 = (h1 + b) >>> 0;
        h2 = (h2 + c) >>> 0;
        h3 = (h3 + d) >>> 0;
        h4 = (h4 + e) >>> 0;
    }

    var words = [h0, h1, h2, h3, h4];
    var digest = [];
    for (var wi = 0; wi < words.length; wi++) {
        digest.push((words[wi] >>> 24) & 0xff);
        digest.push((words[wi] >>> 16) & 0xff);
        digest.push((words[wi] >>> 8) & 0xff);
        digest.push(words[wi] & 0xff);
    }
    return digest;
}

function hmacSha1(keyBytes, messageBytes) {
    var blockSize = 64;
    var key = keyBytes.length > blockSize ? sha1(keyBytes) : keyBytes.slice();
    while (key.length < blockSize) {
        key.push(0x00);
    }

    var oKeyPad = [];
    var iKeyPad = [];
    for (var i = 0; i < blockSize; i++) {
        oKeyPad.push(key[i] ^ 0x5c);
        iKeyPad.push(key[i] ^ 0x36);
    }

    return sha1(oKeyPad.concat(sha1(iKeyPad.concat(messageBytes))));
}

function generateTotp(secretBase32, timestampMs) {
    var keyBytes = base32Decode(secretBase32);
    var counter = Math.floor(timestampMs / 30000);
    var hi = Math.floor(counter / 0x100000000);
    var lo = counter >>> 0;
    var counterBytes = [
        (hi >>> 24) & 0xff,
        (hi >>> 16) & 0xff,
        (hi >>> 8) & 0xff,
        hi & 0xff,
        (lo >>> 24) & 0xff,
        (lo >>> 16) & 0xff,
        (lo >>> 8) & 0xff,
        lo & 0xff
    ];

    var hmac = hmacSha1(keyBytes, counterBytes);
    var offset = hmac[19] & 0x0f;
    var binary = ((hmac[offset] & 0x7f) << 24)
        | ((hmac[offset + 1] & 0xff) << 16)
        | ((hmac[offset + 2] & 0xff) << 8)
        | (hmac[offset + 3] & 0xff);

    var code = String(binary % 1000000);
    while (code.length < 6) {
        code = '0' + code;
    }
    return code;
}

// If fewer than 3.5 seconds remain in the current 30s window, wait for the next window
// so the generated code cannot expire while Maestro types and submits it.
var nowMs = Date.now();
var remainingMs = 30000 - (nowMs % 30000);
if (remainingMs < 3500) {
    sleep(remainingMs + 500);
    nowMs = Date.now();
}

output.totpCode = generateTotp(MAESTRO_TOTP_SECRET, nowMs);
