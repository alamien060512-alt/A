import app.kiln.llama.*;
import app.kiln.core.model.*;
import app.kiln.core.text.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

public class HostTest {
    static int fails = 0;
    static void check(boolean ok, String what) { System.out.println((ok ? "PASS " : "FAIL ") + what); if (!ok) fails++; }
    static byte[] u(String s) { return s.getBytes(StandardCharsets.UTF_8); }

    static String gen(LlamaNative n, long h, String prompt, int max, int stopAfter, long[] stats, int[] status) {
        Utf8StreamDecoder d = new Utf8StreamDecoder();
        StringBuilder sb = new StringBuilder();
        int[] count = {0};
        status[0] = n.nativeGenerate(h, u(prompt), 0f, 1f, 0, 0f, 1f, 0, 42, max, b -> {
            sb.append(d.feed(b)); count[0]++; return stopAfter <= 0 || count[0] < stopAfter;
        }, stats);
        sb.append(d.finish());
        return sb.toString();
    }

    public static void main(String[] a) throws Exception {
        String dir = a[0];
        System.load(dir + "/libkiln_llama.so");
        LlamaNative n = new LlamaNative();
        String sys = n.nativeInit(dir);
        System.out.println("system_info: " + sys);
        check(sys.contains("CPU"), "init reports CPU features");
        String[] devs = n.nativeDevices();
        for (String s : devs) System.out.println("device: " + s.replace('\t', '|'));
        check(devs.length >= 1 && devs[0].contains("\tcpu\t"), "devices lists the CPU backend");
        String accLog = n.nativeLog();
        System.out.println("accelerator log:\n" + accLog);
        check(accLog.contains("GPU (OpenCL): cannot load libggml-opencl.so") && accLog.contains("NPU (Hexagon): cannot load"), "missing accelerators are explained");

        // GGUF reader against real files
        for (String f : new String[]{"qwen05.gguf", "stories260K.gguf"}) {
            try (InputStream in = new FileInputStream(dir + "/models/" + f)) {
                GgufInfo info = GgufReader.INSTANCE.read(in);
                System.out.println(f + ": " + info);
                check(info.getArchitecture() != null && app.kiln.core.LlamaRuntime.INSTANCE.getARCHITECTURES().contains(info.getArchitecture()),
                      f + " architecture is in the generated registry");
            }
        }

        long bad = n.nativeLoad(dir + "/models/does-not-exist.gguf", 512, 4, 256, true, -1, "", 0);
        check(bad == 0 && !n.nativeLastError().isEmpty(), "missing file fails cleanly: " + n.nativeLastError().trim());

        long h = n.nativeLoad(dir + "/models/qwen05.gguf", 2048, 4, 256, true, -1, "", 0);
        check(h != 0, "load qwen2.5-0.5b");
        System.out.println(n.nativeModelInfo(h));
        check(n.nativeModelInfo(h).contains("chat_template=yes"), "model reports a chat template");

        byte[][] roles = {u("system"), u("user")};
        byte[][] contents = {u("You are a concise assistant."), u("What is the capital of France? Answer in one word.")};
        byte[] tpl = n.nativeApplyTemplate(h, roles, contents, true);
        String prompt = new String(tpl, StandardCharsets.UTF_8);
        System.out.println("templated prompt:\n" + prompt);
        check(prompt.contains("<|im_start|>assistant"), "template applied (ChatML for Qwen)");

        long[] st = new long[5]; int[] status = new int[1];
        String out = gen(n, h, prompt, 32, 0, st, status);
        System.out.println("answer: [" + out + "] status=" + status[0] + " stats=" + Arrays.toString(st));
        check(out.toLowerCase().contains("paris"), "greedy answer mentions Paris");
        check(status[0] == 0, "ended at end-of-generation token");
        check(st[0] > 10 && st[2] > 0, "stats populated");

        // Prefix cache: extend the conversation; the earlier prompt should be reused.
        byte[][] roles2 = {u("system"), u("user"), u("assistant"), u("user")};
        byte[][] contents2 = {contents[0], contents[1], u(out.trim()), u("And of Japan?")};
        String prompt2 = new String(n.nativeApplyTemplate(h, roles2, contents2, true), StandardCharsets.UTF_8);
        String out2 = gen(n, h, prompt2, 32, 0, st, status);
        System.out.println("answer2: [" + out2 + "] stats=" + Arrays.toString(st));
        check(st[4] > 20, "KV prefix reused (" + st[4] + " tokens)");
        check(out2.toLowerCase().contains("tokyo"), "second answer mentions Tokyo");

        // Stop from the sink
        byte[][] rs = {u("user")}; byte[][] cs = {u("Count from 1 to 50, separated by commas.")};
        String ps = new String(n.nativeApplyTemplate(h, rs, cs, true), StandardCharsets.UTF_8);
        String out3 = gen(n, h, ps, 100, 3, st, status);
        check(status[0] == 1 && st[2] == 3, "sink returning false stops after 3 tokens (status=" + status[0] + ", n=" + st[2] + ")");

        // Stop from another thread during a long generation
        final long hh = h;
        Thread t = new Thread(() -> { try { Thread.sleep(300); } catch (Exception e) {} n.nativeRequestStop(hh); });
        t.start();
        byte[][] r3 = {u("user")}; byte[][] c3 = {u("Write a very long story about a dragon.")};
        String p3 = new String(n.nativeApplyTemplate(h, r3, c3, true), StandardCharsets.UTF_8);
        long t0 = System.currentTimeMillis();
        int rc = n.nativeGenerate(h, u(p3), 0.8f, 0.95f, 40, 0.05f, 1.1f, 64, 1, 2000, b -> true, st);
        long el = System.currentTimeMillis() - t0;
        t.join();
        check(rc == 1 && st[2] < 2000, "requestStop() from another thread stops generation (rc=" + rc + ", tokens=" + st[2] + ", " + el + " ms)");

        // After an abort the cache must still be coherent: same prompt twice gives same greedy output.
        String again1 = gen(n, h, p3, 12, 0, st, status);
        String again2 = gen(n, h, p3, 12, 0, st, status);
        check(again1.equals(again2) && st[4] > 0, "cache coherent after abort (reused " + st[4] + ")");
        // After a stop, generation still works
        String out4 = gen(n, h, prompt, 16, 0, st, status);
        check(out4.toLowerCase().contains("paris"), "generation works again after a stop");

        // Too-long prompt is refused
        StringBuilder big = new StringBuilder(); for (int i = 0; i < 3000; i++) big.append("word ");
        int rcBig = n.nativeGenerate(h, u(big.toString()), 0f, 1f, 0, 0f, 1f, 0, 1, 10, b -> true, st);
        check(rcBig == -2, "prompt longer than context is refused (rc=" + rcBig + ")");

        int tokCount = n.nativeCountTokens(h, u("Hello world"));
        check(tokCount > 0 && tokCount < 10, "token count " + tokCount);

        long[] b = new long[2];
        int brc = n.nativeBench(h, 128, 32, b);
        System.out.printf("bench: pp128 %.1f t/s, tg32 %.1f t/s%n", 128 / (b[0] / 1e6), 32 / (b[1] / 1e6));
        check(brc == 0 && b[0] > 0 && b[1] > 0, "benchmark runs");
        n.nativeUnload(h);

        // Model without a chat template
        long hs = n.nativeLoad(dir + "/models/stories260K.gguf", 256, 2, 64, false, -1, "", 0);
        check(hs != 0, "load stories260K without mmap");
        check(n.nativeApplyTemplate(hs, roles, contents, true) == null, "no template -> null (Kotlin falls back to ChatML)");
        String story = gen(n, hs, "Once upon a time", 30, 0, st, status);
        System.out.println("story: " + story);
        check(st[2] > 0, "tiny model generates");
        n.nativeUnload(hs);

        // Vision through libmtmd (llama.cpp's own test image of a newspaper).
        long hv = n.nativeLoad(dir + "/models/smolvlm.gguf", 4096, 4, 512, true, -1, "", 0);
        check(hv != 0, "load vision model");
        check(n.nativeMtmdLoad(hv, dir + "/models/does-not-exist.gguf", 4, false) == -1, "missing projector fails cleanly");
        int caps = n.nativeMtmdLoad(hv, dir + "/models/smolvlm-mmproj.gguf", 4, false);
        check(caps == 1, "projector loads with vision capability (caps=" + caps + ")");
        String marker = n.nativeMediaMarker();
        byte[][] vroles = {u("user")};
        byte[][] vcontents = {u(marker + "What is the name of this newspaper?")};
        byte[] vprompt = n.nativeApplyTemplate(hv, vroles, vcontents, true);
        check(vprompt != null && new String(vprompt, StandardCharsets.UTF_8).contains(marker), "template keeps the media marker");
        byte[] img = java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(dir, "models", "test-1.jpeg"));
        long[] vs = new long[5];
        StringBuilder ans = new StringBuilder();
        Utf8StreamDecoder vd = new Utf8StreamDecoder();
        int vst = n.nativeGenerateMedia(hv, vprompt, new byte[][]{img}, 0f, 1f, 0, 0f, 1f, 0, 42, 40, bytes -> { ans.append(vd.feed(bytes)); return true; }, vs);
        ans.append(vd.finish());
        System.out.println("vision answer: " + ans + " (prompt tokens incl. image " + vs[0] + ")");
        check(vst == 0 || vst == 3, "vision generation finishes (status " + vst + ")");
        check(vs[0] > 50, "image became many tokens");
        check(ans.toString().toLowerCase().contains("new york"), "model reads the newspaper name");
        int badMedia = n.nativeGenerateMedia(hv, vprompt, new byte[][]{u("not an image")}, 0f, 1f, 0, 0f, 1f, 0, 42, 5, bytes -> true, vs);
        check(badMedia < 0 && n.nativeLastError().contains("decoded"), "undecodable media reports an error");
        String after = gen(n, hv, "Hello", 5, 0, st, status);
        check(st[4] == 0, "text generation after media starts from a clean cache");
        n.nativeUnload(hv);

        System.out.println(fails == 0 ? "ALL PASSED" : (fails + " FAILED"));
        System.exit(fails == 0 ? 0 : 1);
    }
}
