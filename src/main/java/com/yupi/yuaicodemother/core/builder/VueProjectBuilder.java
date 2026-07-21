package com.yupi.yuaicodemother.core.builder;

import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.RuntimeUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 构建 Vue 项目
 */
@Slf4j
@Component
public class VueProjectBuilder {

    private static final int MAX_SEARCH_DEPTH = 4;

    /**
     * 异步构建 Vue 项目
     *
     * @param projectPath
     */
    public void buildProjectAsync(String projectPath) {
        Thread.ofVirtual().name("vue-builder-" + System.currentTimeMillis())
                .start(() -> {
                    try {
                        buildProject(projectPath);
                    } catch (Exception e) {
                        log.error("异步构建 Vue 项目时发生异常: {}", e.getMessage(), e);
                    }
                });
    }

    /**
     * 构建 Vue 项目
     *
     * @param projectPath 项目根目录路径
     * @return 是否构建成功
     */
    public boolean buildProject(String projectPath) {
        File baseDir = new File(projectPath);
        if (!baseDir.exists() || !baseDir.isDirectory()) {
            log.error("项目目录不存在：{}", projectPath);
            return false;
        }
        File projectRoot = findProjectRoot(baseDir);
        if (projectRoot == null) {
            log.error("项目目录中没有 package.json 文件：{}", projectPath);
            return false;
        }
        log.info("开始构建 Vue 项目：{}", projectRoot.getAbsolutePath());
        // 执行 npm install
        if (!executeNpmInstall(projectRoot)) {
            log.error("npm install 执行失败：{}", projectRoot.getAbsolutePath());
            return false;
        }
        // 执行 npm run build
        if (!executeNpmBuild(projectRoot)) {
            log.error("npm run build 执行失败：{}", projectRoot.getAbsolutePath());
            return false;
        }
        // 验证 dist 目录是否生成
        File builtDistDir = new File(projectRoot, "dist");
        if (!builtDistDir.exists() || !builtDistDir.isDirectory()) {
            log.error("构建完成但 dist 目录未生成：{}", projectRoot.getAbsolutePath());
            return false;
        }
        // 将 dist 同步到应用根目录，保证预览路径一致
        syncDistToBaseDir(baseDir, builtDistDir);
        log.info("Vue 项目构建成功，dist 目录：{}", new File(baseDir, "dist").getAbsolutePath());
        return true;
    }

    /**
     * 获取用于预览/部署的 dist 目录
     *
     * @param baseDir 应用根目录
     * @return dist 目录
     */
    public File getPreviewDistDir(File baseDir) {
        File distDir = new File(baseDir, "dist");
        if (distDir.exists() && distDir.isDirectory()) {
            return distDir;
        }
        File builtDistDir = findBuiltDistDir(baseDir);
        if (builtDistDir != null) {
            syncDistToBaseDir(baseDir, builtDistDir);
            return new File(baseDir, "dist");
        }
        return null;
    }

    /**
     * 查找实际包含 package.json 的项目目录
     */
    private File findProjectRoot(File baseDir) {
        File packageJsonFile = new File(baseDir, "package.json");
        if (packageJsonFile.exists()) {
            return baseDir;
        }
        return findProjectRootRecursive(baseDir, 0);
    }

    private File findProjectRootRecursive(File currentDir, int depth) {
        if (depth > MAX_SEARCH_DEPTH) {
            return null;
        }
        File[] children = currentDir.listFiles(File::isDirectory);
        if (children == null) {
            return null;
        }
        for (File child : children) {
            String dirName = child.getName();
            if ("node_modules".equals(dirName) || "dist".equals(dirName) || ".git".equals(dirName)) {
                continue;
            }
            if (new File(child, "package.json").exists()) {
                return child;
            }
            File nestedRoot = findProjectRootRecursive(child, depth + 1);
            if (nestedRoot != null) {
                return nestedRoot;
            }
        }
        return null;
    }

    /**
     * 查找已构建的 dist 目录
     */
    private File findBuiltDistDir(File baseDir) {
        List<File> distDirs = new ArrayList<>();
        collectDistDirs(baseDir, distDirs, 0);
        return distDirs.stream()
                .min(Comparator.comparingInt(dir -> dir.getAbsolutePath().length()))
                .orElse(null);
    }

    private void collectDistDirs(File currentDir, List<File> distDirs, int depth) {
        if (depth > MAX_SEARCH_DEPTH) {
            return;
        }
        File[] children = currentDir.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            if (!child.isDirectory()) {
                continue;
            }
            String dirName = child.getName();
            if ("node_modules".equals(dirName) || ".git".equals(dirName)) {
                continue;
            }
            if ("dist".equals(dirName) && new File(child, "index.html").exists()) {
                distDirs.add(child);
                continue;
            }
            collectDistDirs(child, distDirs, depth + 1);
        }
    }

    /**
     * 将构建产物复制到应用根目录，统一预览路径
     */
    private void syncDistToBaseDir(File baseDir, File builtDistDir) {
        File targetDistDir = new File(baseDir, "dist");
        if (targetDistDir.getAbsolutePath().equals(builtDistDir.getAbsolutePath())) {
            return;
        }
        if (targetDistDir.exists()) {
            FileUtil.del(targetDistDir);
        }
        FileUtil.copyContent(builtDistDir, targetDistDir, true);
    }

    /**
     * 执行 npm install 命令
     */
    private boolean executeNpmInstall(File projectDir) {
        log.info("执行 npm install...");
        String command = String.format("%s install", buildCommand("npm"));
        return executeCommand(projectDir, command, 300); // 5分钟超时
    }

    /**
     * 执行 npm run build 命令
     */
    private boolean executeNpmBuild(File projectDir) {
        log.info("执行 npm run build...");
        String command = String.format("%s run build", buildCommand("npm"));
        return executeCommand(projectDir, command, 180); // 3分钟超时
    }

    /**
     * 根据操作系统构造命令
     *
     * @param baseCommand
     * @return
     */
    private String buildCommand(String baseCommand) {
        if (isWindows()) {
            return baseCommand + ".cmd";
        }
        return baseCommand;
    }

    /**
     * 操作系统检测
     *
     * @return
     */
    private boolean isWindows() {
        return System.getProperty("os.name").toLowerCase().contains("windows");
    }

    /**
     * 执行命令
     *
     * @param workingDir     工作目录
     * @param command        命令字符串
     * @param timeoutSeconds 超时时间（秒）
     * @return 是否执行成功
     */
    private boolean executeCommand(File workingDir, String command, int timeoutSeconds) {
        try {
            log.info("在目录 {} 中执行命令: {}", workingDir.getAbsolutePath(), command);
            Process process = RuntimeUtil.exec(
                    null,
                    workingDir,
                    command.split("\\s+") // 命令分割为数组
            );
            // 等待进程完成，设置超时
            boolean finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
            if (!finished) {
                log.error("命令执行超时（{}秒），强制终止进程", timeoutSeconds);
                process.destroyForcibly();
                return false;
            }
            int exitCode = process.exitValue();
            if (exitCode == 0) {
                log.info("命令执行成功: {}", command);
                return true;
            } else {
                log.error("命令执行失败，退出码: {}", exitCode);
                return false;
            }
        } catch (Exception e) {
            log.error("执行命令失败: {}, 错误信息: {}", command, e.getMessage());
            return false;
        }
    }

}
