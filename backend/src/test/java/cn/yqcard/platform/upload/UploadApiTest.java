package cn.yqcard.platform.upload;

import cn.yqcard.common.ErrorCode;
import cn.yqcard.framework.config.YqProperties;
import cn.yqcard.test.IntegrationTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 文件上传统一入口（接口 #98）：四类登录态任一即可；按 bizType 校验格式与大小；返回 /files/ 静态地址。 */
class UploadApiTest extends IntegrationTestBase {

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0x0D,
            'I', 'H', 'D', 'R', 0, 0, 0, 1, 0, 0, 0, 1, 8, 6, 0, 0, 0};
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 0x10, 'J', 'F', 'I', 'F', 0, 1};
    private static final byte[] PDF = "%PDF-1.4\n%âãÏÓ\n1 0 obj<<>>endobj\n%%EOF".getBytes();
    /** 可执行文件的文件头（MZ），伪装成 png 传入 */
    private static final byte[] EXE_AS_PNG = {'M', 'Z', (byte) 0x90, 0, 3, 0, 0, 0, 4, 0, 0, 0};

    @Autowired
    private YqProperties properties;

    private final List<Path> uploaded = new ArrayList<>();

    @AfterEach
    void deleteUploadedFiles() {
        for (Path path : uploaded) {
            try {
                Files.deleteIfExists(path);
            } catch (IOException ignored) {
                // 测试清理失败不影响结果
            }
        }
    }

    private JsonNode upload(byte[] content, String filename, String bizType, String token) throws Exception {
        MockMultipartHttpServletRequestBuilder builder = MockMvcRequestBuilders.multipart("/api/v1/upload")
                .file(new MockMultipartFile("file", filename, "application/octet-stream", content));
        if (bizType != null) {
            builder.param("bizType", bizType);
        }
        return call(builder, token);
    }

    private JsonNode uploadWithoutFile(String bizType, String token) throws Exception {
        return call(MockMvcRequestBuilders.multipart("/api/v1/upload").param("bizType", bizType), token);
    }

    private Path localPath(JsonNode result) {
        String url = result.get("url").asText();
        assertThat(url).startsWith("/files/");
        return Path.of(properties.getUpload().getDir()).resolve(url.substring("/files/".length()));
    }

    @Test
    void uploadStoresFileAndReturnsUrlForEveryAudience() throws Exception {
        JsonNode admin = data(upload(PNG, "cover.png", "merchant", adminLogin("ops01")));
        assertThat(admin.get("url").asText()).startsWith("/files/merchant/").endsWith(".png");
        assertThat(admin.get("expiresIn").asLong()).isZero();
        assertThat(admin.get("uploadedBy").asText()).isEqualTo("admin");
        Path stored = localPath(admin);
        uploaded.add(stored);
        assertThat(Files.exists(stored)).isTrue();
        assertThat(Files.readAllBytes(stored)).isEqualTo(PNG);
        // 文件名随机，不含原始文件名
        assertThat(stored.getFileName().toString()).doesNotContain("cover").hasSize(36);

        // /files/** 是静态资源，拿到 url 就能访问
        MvcResult served = mockMvc.perform(MockMvcRequestBuilders.get(admin.get("url").asText())).andReturn();
        assertThat(served.getResponse().getStatus()).isEqualTo(200);
        assertThat(served.getResponse().getContentAsByteArray()).isEqualTo(PNG);

        JsonNode verify = data(upload(JPEG, "student.jpg", "student_verify", verifyToken(7, 3, 1)));
        assertThat(verify.get("url").asText()).startsWith("/files/student_verify/").endsWith(".jpg");
        assertThat(verify.get("uploadedBy").asText()).isEqualTo("verify");
        uploaded.add(localPath(verify));
        JsonNode channel = data(upload(PDF, "contract.pdf", "contract", channelToken(11)));
        assertThat(channel.get("url").asText()).startsWith("/files/contract/").endsWith(".pdf");
        assertThat(channel.get("uploadedBy").asText()).isEqualTo("channel");
        uploaded.add(localPath(channel));
        JsonNode user = data(upload(PNG, "pay.png", "voucher", userToken("uploader")));
        assertThat(user.get("url").asText()).startsWith("/files/voucher/").endsWith(".png");
        assertThat(user.get("uploadedBy").asText()).isEqualTo("user");
        uploaded.add(localPath(user));
        // jpeg 扩展名同样接受
        JsonNode jpeg = data(upload(JPEG, "photo.jpeg", "merchant", adminLogin("admin")));
        assertThat(jpeg.get("url").asText()).endsWith(".jpeg");
        uploaded.add(localPath(jpeg));

        assertCode(upload(PNG, "a.png", "merchant", null), ErrorCode.UNAUTHORIZED);
        assertCode(upload(PNG, "a.png", "merchant", "not-a-jwt"), ErrorCode.UNAUTHORIZED);
    }

    @Test
    void uploadRejectsBadBizTypeFormatAndSize() throws Exception {
        String admin = adminLogin("admin");
        long before = countUploads();

        assertCode(upload(PNG, "a.png", "avatar", admin), ErrorCode.PARAM);
        assertCode(upload(PNG, "a.png", null, admin), ErrorCode.PARAM);
        assertCode(uploadWithoutFile("merchant", admin), ErrorCode.PARAM);
        // 不是 multipart 的请求也按参数错误返回
        assertCode(post("/api/v1/upload", Map.of("bizType", "merchant"), admin), ErrorCode.PARAM);
        assertCode(upload(new byte[0], "empty.png", "merchant", admin), ErrorCode.PARAM);
        // 扩展名不符 / 缺扩展名 / 文件头与扩展名不符
        assertCode(upload(EXE_AS_PNG, "setup.exe", "merchant", admin), ErrorCode.PARAM);
        assertCode(upload(EXE_AS_PNG, "cover", "merchant", admin), ErrorCode.PARAM);
        assertCode(upload(EXE_AS_PNG, "cover.png", "merchant", admin), ErrorCode.PARAM);
        assertCode(upload(PDF, "contract.exe", "contract", admin), ErrorCode.PARAM);
        assertCode(upload(PNG, "student.php", "student_verify", admin), ErrorCode.PARAM);
        // 大小：merchant 上限 5MB，contract 上限 20MB（spring.servlet.multipart 之内）
        assertCode(upload(new byte[5 * 1024 * 1024 + 1], "big.png", "merchant", admin), ErrorCode.PARAM);
        assertCode(upload(new byte[20 * 1024 * 1024 + 1], "big.pdf", "contract", admin), ErrorCode.PARAM);
        JsonNode msg = upload(new byte[5 * 1024 * 1024 + 1], "big.png", "merchant", admin);
        assertThat(msg(msg)).contains("5MB");

        assertThat(countUploads()).isEqualTo(before);
    }

    private long countUploads() throws IOException {
        Path dir = Path.of(properties.getUpload().getDir());
        if (!Files.exists(dir)) {
            return 0;
        }
        try (var stream = Files.walk(dir)) {
            return stream.filter(Files::isRegularFile).count();
        }
    }
}
