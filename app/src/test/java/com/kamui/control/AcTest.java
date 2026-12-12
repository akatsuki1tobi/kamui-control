package com.kamui.control;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** The air-conditioner encoders must give the same bytes as real remotes (details are printed on failure). */
public class AcTest {
    @Test public void commonBrands() { assertEquals(0, AcVectors.run()); }

    @Test public void moreBrands() { assertEquals(0, AcVectorsMore.run()); }
}
