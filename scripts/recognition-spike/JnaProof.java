// Recognition spike: calls the Windows handwriting recogniser from the JVM through JNA,
// using the flat C API (recapis.h). Not part of the app. Prints expected, result, ms.
// mshwstaging.dll exports no EndInkInput, GetBestAlternate or GetConfidenceLevel, so no confidence.
// usage: java -cp <jna.jar> JnaProof.java <samples.tsv>
// TSV line: expected <TAB> x,y x,y ...;x,y ...      (page points, strokes split by ';')
import com.sun.jna.Function;
import com.sun.jna.Memory;
import com.sun.jna.NativeLibrary;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.PointerByReference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

public class JnaProof {
    static NativeLibrary dll;

    static int call(String name, Object... args) {
        Function f = dll.getFunction(name);
        return f.invokeInt(args);
    }

    static void check(String name, Object... args) {
        int hr = call(name, args);
        if (hr < 0) throw new IllegalStateException(name + " failed: 0x" + Integer.toHexString(hr));
    }

    static void putGuid(Memory m, long at, String text) {
        UUID u = UUID.fromString(text);
        long hi = u.getMostSignificantBits(), lo = u.getLeastSignificantBits();
        m.setInt(at, (int) (hi >>> 32));
        m.setShort(at + 4, (short) (hi >>> 16));
        m.setShort(at + 6, (short) hi);
        for (int i = 0; i < 8; i++) m.setByte(at + 8 + i, (byte) (lo >>> (56 - 8 * i)));
    }

    public static void main(String[] args) throws Exception {
        long start = System.nanoTime();
        dll = NativeLibrary.getInstance("C:\\Program Files\\Common Files\\Microsoft Shared\\Ink\\mshwstaging.dll");
        Memory clsid = new Memory(16);
        putGuid(clsid, 0, "6D1087D7-61D2-495F-9293-5B7B1C3FCEAB"); // English (US)
        PointerByReference recognizer = new PointerByReference();
        check("CreateRecognizer", clsid, recognizer);

        // PACKET_PROPERTY[2]: GUID, logical min, logical max, units, resolution (32 bytes each)
        Memory props = new Memory(64);
        props.clear();
        String[] axes = {"598A6A8F-52C0-4BA0-93AF-AF357411A561", "B53F9F75-04E0-4498-A7EE-C30DBB5A9011"};
        for (int i = 0; i < 2; i++) {
            putGuid(props, i * 32, axes[i]);
            props.setInt(i * 32 + 16, Integer.MIN_VALUE);
            props.setInt(i * 32 + 20, Integer.MAX_VALUE);
            props.setInt(i * 32 + 24, 2); // centimetres
            props.setFloat(i * 32 + 28, 1000f);
        }
        Memory description = new Memory(40); // PACKET_DESCRIPTION, 64-bit layout
        description.clear();
        description.setInt(0, 8);
        description.setInt(4, 2);
        description.setPointer(8, props);
        Memory identity = new Memory(24);
        identity.clear();
        identity.setFloat(0, 1f);
        identity.setFloat(12, 1f);
        System.out.printf("load and create: %.1f ms%n", (System.nanoTime() - start) / 1e6);

        for (String line : Files.readAllLines(Path.of(args[0]))) {
            String[] parts = line.split("\t");
            long began = System.nanoTime();
            PointerByReference context = new PointerByReference();
            check("CreateContext", recognizer.getValue(), context);
            Pointer hrc = context.getValue();
            for (String stroke : parts[1].split(";")) {
                String[] points = stroke.split(" ");
                Memory packets = new Memory(points.length * 8L);
                for (int i = 0; i < points.length; i++) {
                    String[] xy = points[i].split(",");
                    // points to HIMETRIC (0.01 mm)
                    packets.setInt(i * 8L, (int) Math.round(Double.parseDouble(xy[0]) * 2540 / 72));
                    packets.setInt(i * 8L + 4, (int) Math.round(Double.parseDouble(xy[1]) * 2540 / 72));
                }
                check("AddStroke", hrc, description, (int) packets.size(), packets, identity);
            }
            check("Process", hrc, new IntByReference());
            Memory text = new Memory(2048);
            IntByReference size = new IntByReference(1023);
            check("GetBestResultString", hrc, size, text);
            String best = new String(text.getCharArray(0, size.getValue())).replace("\0", "");

            call("DestroyContext", hrc);
            System.out.printf("%s	%s	%.1f%n",
                    parts[0], best.strip(), (System.nanoTime() - began) / 1e6);
        }
        call("DestroyRecognizer", recognizer.getValue());
    }
}
