package com.extr.file;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Locale;
import java.util.UUID;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class TemplateQuestionImages {
    public static final int MAX_INPUT_BYTES = 8 * 1024 * 1024;
    private static final long MAX_INPUT_PIXELS = 16_000_000;
    private static final int MAX_SIDE = 2400;
    private static final Logger log = LoggerFactory.getLogger(TemplateQuestionImages.class);
    private final Path directory;

    private record Decoded(BufferedImage image, String format) {}

    public TemplateQuestionImages(@Value("${examxx.upload-dir}") String uploadDirectory) {
        directory = Path.of(uploadDirectory).toAbsolutePath().normalize().resolve("question").resolve("imported");
    }

    public void validateForImport(byte[] source) {
        decode(source).image().flush();
    }

    public String storeForImport(byte[] source) throws IOException {
        if (!TransactionSynchronizationManager.isSynchronizationActive())
            throw new IllegalStateException("图片导入需要数据库事务");
        Decoded decoded = decode(source);
        BufferedImage original = decoded.image();
        String format = decoded.format();
        try {
            BufferedImage image = resize(original, format);
            try {
                return store(image, format);
            } finally {
                if (image != original) image.flush();
            }
        } finally {
            original.flush();
        }
    }

    private Decoded decode(byte[] source) {
        if (source.length == 0 || source.length > MAX_INPUT_BYTES)
            throw new IllegalArgumentException("图片大小无效，单张图片不能超过 8 MB");
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(source))) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw new IllegalArgumentException("题干图片仅支持可读取的 PNG 或 JPEG");
            var reader = readers.next();
            try {
                String type = reader.getFormatName().toLowerCase(Locale.ROOT);
                String format = switch (type) {
                    case "png" -> "png";
                    case "jpg", "jpeg" -> "jpeg";
                    default -> throw new IllegalArgumentException("题干图片仅支持 PNG 或 JPEG");
                };
                reader.setInput(input, true, true);
                int width = reader.getWidth(0), height = reader.getHeight(0);
                if (width <= 0 || height <= 0 || (long) width * height > MAX_INPUT_PIXELS)
                    throw new IllegalArgumentException("图片像素超过 1600 万，请缩小图片后再导入");
                return new Decoded(reader.read(0), format);
            } finally {
                reader.dispose();
            }
        } catch (IOException error) {
            throw new IllegalArgumentException("图片已损坏，请重新插入 PNG 或 JPEG", error);
        }
    }

    private BufferedImage resize(BufferedImage original, String format) {
        int width = original.getWidth(), height = original.getHeight();
        double scale = Math.min(1, (double) MAX_SIDE / Math.max(width, height));
        boolean convertJpeg = format.equals("jpeg") && original.getColorModel().getNumColorComponents() != 3;
        if (scale == 1 && !convertJpeg) return original;
        int imageType = format.equals("png") && original.getColorModel().hasAlpha()
                ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB;
        BufferedImage result = new BufferedImage(
                Math.max(1, (int) Math.round(width * scale)),
                Math.max(1, (int) Math.round(height * scale)), imageType);
        Graphics2D painter = result.createGraphics();
        try {
            painter.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            painter.drawImage(original, 0, 0, result.getWidth(), result.getHeight(), null);
        } finally {
            painter.dispose();
        }
        return result;
    }

    private String store(BufferedImage image, String format) throws IOException {
        Files.createDirectories(directory);
        String filename = UUID.randomUUID() + (format.equals("jpeg") ? ".jpg" : ".png");
        Path target = directory.resolve(filename);
        Files.createFile(target);
        try {
            write(image, format, target);
            if (Files.size(target) > MAX_INPUT_BYTES)
                throw new IllegalArgumentException("压缩后图片仍超过 8 MB，请缩小后重新导入");
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    if (status == STATUS_ROLLED_BACK) remove(target);
                }
            });
        } catch (IOException | RuntimeException error) {
            remove(target);
            throw error;
        }
        return "files/question/imported/" + filename;
    }

    private void write(BufferedImage image, String format, Path target) throws IOException {
        var writers = ImageIO.getImageWritersByFormatName(format);
        if (!writers.hasNext()) throw new IOException("图片编码器不可用");
        var writer = writers.next();
        try (var stream = Files.newOutputStream(target, StandardOpenOption.WRITE);
                var output = new MemoryCacheImageOutputStream(stream)) {
            writer.setOutput(output);
            ImageWriteParam settings = writer.getDefaultWriteParam();
            if (format.equals("jpeg")) {
                settings.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                settings.setCompressionQuality(0.9f);
            }
            writer.write(null, new IIOImage(image, null, null), settings);
        } finally {
            writer.dispose();
        }
    }

    private void remove(Path target) {
        try {
            Files.deleteIfExists(target);
        } catch (IOException error) {
            log.warn("无法清理未完成导入的图片 {}", target.getFileName(), error);
        }
    }
}
