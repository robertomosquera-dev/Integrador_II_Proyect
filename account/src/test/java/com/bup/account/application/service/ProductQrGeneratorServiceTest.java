package com.bup.account.application.service;

import com.bup.account.application.dto.DestinationProductResponse;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.client.j2se.BufferedImageLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;

import static org.assertj.core.api.Assertions.assertThat;

class ProductQrGeneratorServiceTest {

    @Test
    void genera_un_png_que_contiene_los_datos_del_destinatario() throws Exception {
        DestinationProductResponse destination = new DestinationProductResponse(
                "12345678901234567890", "1234567890123456", "Ana Torres");

        byte[] png = new ProductQrGeneratorService(new ObjectMapper()).generateQr(destination);

        var image = ImageIO.read(new ByteArrayInputStream(png));
        assertThat(image).isNotNull();
        assertThat(image.getWidth()).isEqualTo(300);
        String content = new QRCodeReader().decode(new BinaryBitmap(
                new HybridBinarizer(new BufferedImageLuminanceSource(image)))).getText();
        assertThat(content).startsWith("banking-platform:transfer:v1:");
        assertThat(content).contains("12345678901234567890", "1234567890123456", "Ana Torres");
    }
}
