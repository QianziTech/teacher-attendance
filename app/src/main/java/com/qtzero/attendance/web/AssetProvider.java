package com.qtzero.attendance.web;

import java.io.IOException;

public interface AssetProvider {
    byte[] loadAsset(String name) throws IOException;
}