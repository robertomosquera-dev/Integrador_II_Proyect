package com.bup.account.application.service;

import com.bup.account.application.dto.DestinationProductResponse;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class ProductQrGeneratorService {

    private final ObjectMapper objectMapper;

    public byte[] generateQr(DestinationProductResponse destination)
            throws WriterException, IOException {

        String content = "banking-platform:transfer:v1:"
                + objectMapper.writeValueAsString(destination);

        BitMatrix bitMatrix = new QRCodeWriter().encode(
                content,
                BarcodeFormat.QR_CODE,
                300,
                300,
                Map.of(EncodeHintType.CHARACTER_SET, "UTF-8")
        );

        ByteArrayOutputStream output = new ByteArrayOutputStream();
        MatrixToImageWriter.writeToStream(bitMatrix, "PNG", output);

        return output.toByteArray();
    }
}
