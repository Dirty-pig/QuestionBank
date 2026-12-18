package com.extr.file.util;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Date;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.util.FileCopyUtils;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.MultipartHttpServletRequest;

/**
 * 上传文件
 * @author scar
 *
 */
public class FileUploadUtil {

	private static Log log = LogFactory.getLog(FileUploadUtil.class);
    private static final long MAX_UPLOAD_BYTES = 20L * 1024 * 1024;

    private static void requireSegment(String value) {
        if (value == null || value.isBlank() || value.equals(".") || value.equals("..")
                || value.endsWith(".") || value.endsWith(" ")
                || value.chars().anyMatch(c -> c < 32 || "<>:\"/\\|?*".indexOf(c) >= 0)) {
            throw new IllegalArgumentException("文件名或账号路径无效");
        }
    }

    private static String extension(String filename, boolean image) {
        requireSegment(filename);
        int dot = filename.lastIndexOf('.');
        String suffix = dot < 0 ? "" : filename.substring(dot).toLowerCase(java.util.Locale.ROOT);
        if (!(image ? java.util.Set.of(".jpg", ".jpeg", ".png") : java.util.Set.of(".xls", ".xlsx")).contains(suffix)) {
            throw new IllegalArgumentException(image ? "请选择 JPG、JPEG 或 PNG 图片" : "请选择 xls 或 xlsx 文件");
        }
        return suffix;
    }

    private static java.nio.file.Path directory(String username, boolean temporary, boolean create) throws IOException {
        requireSegment(username);
        String base = System.getProperty("catalina.base");
        if (base == null || base.isBlank()) base = System.getProperty("user.dir");
        var root = java.nio.file.Path.of(base).toAbsolutePath().normalize().resolve("webapps").resolve("files").resolve("question");
        if (create) java.nio.file.Files.createDirectories(root);
        root = root.toRealPath();
        var current = root;
        for (String segment : temporary ? List.of(username, "tmp") : List.of(username)) {
            current = current.resolve(segment);
            if (java.nio.file.Files.isSymbolicLink(current)) throw new IllegalArgumentException("上传目录无效");
            if (create) java.nio.file.Files.createDirectories(current);
            current = current.toRealPath();
            if (!current.startsWith(root)) throw new IllegalArgumentException("上传目录无效");
        }
        return current;
    }

    private static java.nio.file.Path save(MultipartFile file, String username, boolean image) throws IOException {
        String suffix = extension(file.getOriginalFilename(), image);
        if (file.isEmpty() || file.getSize() > MAX_UPLOAD_BYTES) throw new IllegalArgumentException("文件不能为空且不能超过20MB");
        var folder = directory(username, !image, true);
        var target = folder.resolve(java.util.UUID.randomUUID() + suffix).normalize();
        if (!target.getParent().equals(folder)) throw new IllegalArgumentException("上传目标无效");
        boolean created = false;
        try (var input = file.getInputStream(); var output = java.nio.file.Files.newOutputStream(target,
                java.nio.file.StandardOpenOption.CREATE_NEW, java.nio.file.StandardOpenOption.WRITE)) {
            created = true;
            byte[] buffer = new byte[8192];
            long size = 0;
            for (int read; (read = input.read(buffer)) != -1;) {
                size += read;
                if (size > MAX_UPLOAD_BYTES) throw new IllegalArgumentException("文件不能超过20MB");
                output.write(buffer, 0, read);
            }
        } catch (IOException | RuntimeException failure) {
            if (created) java.nio.file.Files.deleteIfExists(target);
            throw failure;
        }
        return target;
    }

    public static List<String> uploadFile(HttpServletRequest request, HttpServletResponse response,
            String username) throws IOException {
        var multipart = org.springframework.web.util.WebUtils.getNativeRequest(request, MultipartHttpServletRequest.class);
        if (multipart == null) throw new IllegalArgumentException("请选择上传文件");
        var files = multipart.getFileMap();
        if (files.isEmpty()) throw new IllegalArgumentException("请选择上传文件");
        List<String> result = new ArrayList<>();
        for (MultipartFile file : files.values()) result.add(save(file, username, false).toString());
        return result;
    }

    public static List<String> uploadImg(HttpServletRequest request, HttpServletResponse response,
            String username) throws IOException {
        var multipart = org.springframework.web.util.WebUtils.getNativeRequest(request, MultipartHttpServletRequest.class);
        if (multipart == null) throw new IllegalArgumentException("请选择上传图片");
        var files = multipart.getFileMap();
        if (files.isEmpty()) throw new IllegalArgumentException("请选择上传图片");
        List<String> result = new ArrayList<>();
        for (MultipartFile file : files.values()) {
            var target = save(file, username, true);
            result.add("files/question/" + username + "/" + target.getFileName());
        }
        return result;
    }

    /** Accept old pending uploads only when they resolve to this user's own temporary directory. */
    public static java.nio.file.Path resolveQuestionFile(String value, String username) {
        try {
            if (value == null || value.isBlank()) throw new IllegalArgumentException("请先上传题目文件");
            value = value.trim();
            if (value.startsWith("\"") && value.endsWith("\"") && value.length() > 1) value = value.substring(1, value.length() - 1);
            var folder = directory(username, true, false);
            var supplied = java.nio.file.Path.of(value);
            var target = (supplied.isAbsolute() ? supplied : folder.resolve(supplied)).normalize();
            if (!folder.equals(target.getParent()) || java.nio.file.Files.isSymbolicLink(target)) throw new IllegalArgumentException("只能导入当前账号已上传的文件");
            extension(target.getFileName().toString(), false);
            var real = target.toRealPath();
            if (!real.getParent().equals(folder) || !java.nio.file.Files.isRegularFile(real)) throw new IllegalArgumentException("上传文件无效");
            return real;
        } catch (IOException | java.nio.file.InvalidPathException error) {
            throw new IllegalArgumentException("上传文件不存在或路径无效，请重新上传", error);
        }
    }

	public static void copyFile(String oldPath, String newPath) { 
		try {
			int bytesum = 0;
			int byteread = 0;
			File oldfile = new File(oldPath);
			if (oldfile.exists()) { //文件存在时 
				InputStream inStream = new FileInputStream(oldPath); //读入原文件 
				FileOutputStream fs = new FileOutputStream(newPath);
				byte[] buffer = new byte[2000];
				while ( (byteread = inStream.read(buffer)) != -1) {
					bytesum += byteread; //字节数 文件大小 
					fs.write(buffer, 0, byteread);
				}
				fs.close();
				inStream.close();
			}
		}catch (Exception e) {
			System.out.println("复制单个文件操作出错");
			e.printStackTrace();
			return;
		}
		File oldfile = new File(oldPath);
		oldfile.delete();
	}
}
