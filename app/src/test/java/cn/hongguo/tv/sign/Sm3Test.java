package cn.hongguo.tv.sign;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

public final class Sm3Test {
    @Test public void standardShortVectorsMatch() {
        assertEquals("1ab21d8355cfa17f8e61194831e81a8f22bec8c728fefb747ed035eb5082aa2b",
                Sm3.hex(Sm3.digest(new byte[0])));
        assertEquals("66c7f0f462eeedd9d1f2d46bdc10e4e24167c4875cf2f7a2297da02b8f4ba8e0",
                Sm3.hex(Sm3.digest("abc".getBytes(StandardCharsets.UTF_8))));
    }

    @Test public void paddingAndMultiBlockBoundariesMatch() {
        int[] lengths = {0, 3, 55, 56, 57, 64, 119, 120, 127, 128};
        String[] expected = {
                "1ab21d8355cfa17f8e61194831e81a8f22bec8c728fefb747ed035eb5082aa2b",
                "19e014ed982d40a195687a06084be3e7b721f83795e6fe3f08e6c7b4b78f35f2",
                "897427ca734b1d5f3e13f034079acce59746280594583d02c5a6c44acf45163b",
                "d68962ebd2d25fd44ad79243d7ace9a4763c73259d1b2f377396039bf9ea8c42",
                "62588c393c535b8f5126effed3d7677e2ff79e5c46d441670154f3ea572dcc11",
                "b70475527d5844676c0e31e20a8c19274da05078205227806eaeec4f4c204841",
                "da5909e87479d80b6453925a22ad81fe9a67bd173d4796ef4159d42b6427e4e7",
                "36781c4d79793a9180a68778ec8692f7bed3ae454425731340be59e5325cee23",
                "883b53f030fc85ca1a452c2520971474de0445f64249c58f7588f702d69601f7",
                "80a9e6dfee699d36cfa8fbc102c7ef6aafb1ad08c1ea8b4cb28ecb7a7a2d949f"
        };
        for (int i = 0; i < lengths.length; i++) {
            byte[] input = new byte[lengths[i]];
            for (int j = 0; j < input.length; j++) input[j] = (byte) ((j * 31 + 7) & 255);
            assertEquals("length " + lengths[i], expected[i], Sm3.hex(Sm3.digest(input)));
        }
    }

    @Test public void utf8HelperDoesNotChangeBytes() {
        byte[] expected = Sm3.digest("中".getBytes(StandardCharsets.UTF_8));
        assertArrayEquals(expected, Sm3.digestUtf8("中"));
        assertEquals("2a6d9338edced7c59fbfcb454aba86306c0d623c14082a653d8b4a0c6301b935",
                Sm3.hex(expected));
    }

    @Test public void hexIsLowercaseAndDoesNotMutateInput() {
        byte[] input = {0, 1, 15, 16, (byte) 127, (byte) 128, (byte) 255};
        byte[] copy = Arrays.copyOf(input, input.length);
        assertEquals("00010f107f80ff", Sm3.hex(input));
        assertArrayEquals(copy, input);
    }

    @Test(expected = IllegalArgumentException.class)
    public void nullInputIsRejected() {
        Sm3.digest(null);
    }
}
