package com.yupi.yuaicodemother.controller;

import com.yupi.yuaicodemother.constant.AppConstant;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.HandlerMapping;

import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 静态资源访问
 */
@RestController
@RequestMapping("/static")
public class StaticResourceController {

    // 应用生成根目录（用于浏览）
    private static final String PREVIEW_ROOT_DIR = AppConstant.CODE_OUTPUT_ROOT_DIR;

    /**
     * 提供静态资源访问，支持目录重定向
     * 访问格式：http://localhost:8123/api/static/{deployKey}[/{fileName}]
     */
    @GetMapping("/{deployKey}/**")
    public ResponseEntity<Resource> serveStaticResource(
            @PathVariable String deployKey,
            HttpServletRequest request) {
        try {
            // 获取资源路径
            String resourcePath = (String) request.getAttribute(HandlerMapping.PATH_WITHIN_HANDLER_MAPPING_ATTRIBUTE);
            resourcePath = resourcePath.substring(("/static/" + deployKey).length());
            // 如果是目录访问（不带斜杠），重定向到带斜杠的URL
            if (resourcePath.isEmpty()) {
                HttpHeaders headers = new HttpHeaders();
                headers.add("Location", request.getRequestURI() + "/");
                return new ResponseEntity<>(headers, HttpStatus.MOVED_PERMANENTLY);
            }
            // 默认返回 index.html
            if (resourcePath.equals("/")) {
                resourcePath = "/index.html";
            }
            // 构建文件路径
            String filePath = PREVIEW_ROOT_DIR + "/" + deployKey + resourcePath;
            File file = new File(filePath);
            // 检查文件是否存在，尝试查找嵌套目录中的预览文件
            if (!file.exists()) {
                file = resolvePreviewFile(deployKey, resourcePath);
            }
            if (file == null || !file.exists()) {
                return ResponseEntity.notFound().build();
            }
            // 返回文件资源
            Resource resource = new FileSystemResource(file);
            return ResponseEntity.ok()
                    .header("Content-Type", getContentTypeWithCharset(filePath))
                    .body(resource);
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }

    /**
     * 根据文件扩展名返回带字符编码的 Content-Type
     */
    private String getContentTypeWithCharset(String filePath) {
        if (filePath.endsWith(".html")) return "text/html; charset=UTF-8";
        if (filePath.endsWith(".css")) return "text/css; charset=UTF-8";
        if (filePath.endsWith(".js")) return "application/javascript; charset=UTF-8";
        if (filePath.endsWith(".png")) return "image/png";
        if (filePath.endsWith(".jpg")) return "image/jpeg";
        return "application/octet-stream";
    }

    /**
     * 当标准预览路径不存在时，尝试在子目录中查找预览文件
     */
    private File resolvePreviewFile(String deployKey, String resourcePath) {
        File deployDir = new File(PREVIEW_ROOT_DIR, deployKey);
        if (!deployDir.exists() || !deployDir.isDirectory()) {
            return null;
        }
        if ("/index.html".equals(resourcePath) || resourcePath.endsWith("/index.html")) {
            return findPreviewIndexFile(deployDir);
        }
        String relativePath = resourcePath.startsWith("/") ? resourcePath.substring(1) : resourcePath;
        List<File> matchedFiles = new ArrayList<>();
        collectRelativeFiles(deployDir, relativePath, matchedFiles, 0);
        return matchedFiles.stream()
                .min(Comparator.comparingInt(file -> file.getAbsolutePath().length()))
                .orElse(null);
    }

    private File findPreviewIndexFile(File deployDir) {
        File rootDistIndex = new File(deployDir, "dist/index.html");
        if (rootDistIndex.exists()) {
            return rootDistIndex;
        }
        File rootIndex = new File(deployDir, "index.html");
        if (rootIndex.exists()) {
            return rootIndex;
        }
        List<File> indexFiles = new ArrayList<>();
        collectIndexHtmlFiles(deployDir, indexFiles, 0);
        return indexFiles.stream()
                .filter(file -> file.getParentFile() != null && "dist".equals(file.getParentFile().getName()))
                .min(Comparator.comparingInt(file -> file.getAbsolutePath().length()))
                .orElse(indexFiles.stream()
                        .min(Comparator.comparingInt(file -> file.getAbsolutePath().length()))
                        .orElse(null));
    }

    private void collectIndexHtmlFiles(File currentDir, List<File> indexFiles, int depth) {
        if (depth > 4) {
            return;
        }
        File[] children = currentDir.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            if (child.isDirectory()) {
                String dirName = child.getName();
                if ("node_modules".equals(dirName) || ".git".equals(dirName)) {
                    continue;
                }
                collectIndexHtmlFiles(child, indexFiles, depth + 1);
            } else if ("index.html".equals(child.getName())) {
                indexFiles.add(child);
            }
        }
    }

    private void collectRelativeFiles(File currentDir, String relativePath, List<File> matchedFiles, int depth) {
        if (depth > 4) {
            return;
        }
        File candidate = new File(currentDir, relativePath);
        if (candidate.exists() && candidate.isFile()) {
            matchedFiles.add(candidate);
        }
        File[] children = currentDir.listFiles(File::isDirectory);
        if (children == null) {
            return;
        }
        for (File child : children) {
            String dirName = child.getName();
            if ("node_modules".equals(dirName) || ".git".equals(dirName)) {
                continue;
            }
            collectRelativeFiles(child, relativePath, matchedFiles, depth + 1);
        }
    }
}
