# Thành phần bên thứ ba

| Thành phần | Nguồn | Giấy phép |
|---|---|---|
| LVGL v8.3.11 (`firmware/components/lvgl`, đã bỏ docs/demos/examples, rút gọn `esp.cmake`) | https://github.com/lvgl/lvgl | MIT |
| Driver ES8311 (`firmware/components/es8311`, chuyển sang API `i2c_master` mới) | Espressif | Apache-2.0 |
| Font DejaVu Sans / Bold (đã chuyển thành `firmware/main/fonts/*.c` bằng `lv_font_conv`) | https://dejavu-fonts.github.io | Bitstream Vera (dùng tự do) |
| NimBLE, cJSON, ESP-IDF | Espressif / Apache Mynewt | Apache-2.0 / MIT |
| Gradle Wrapper (`android/gradle/wrapper`, `gradlew`) | https://github.com/gradle/gradle (v8.9.0) | Apache-2.0 |
