import org.objectweb.asm.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/** Rewrites CharsetDecoder.decode(ByteBuffer) calls in com/reandroid/arsc/item/StringItem to SyncDecode.decode. */
public class PatchArsc {
    public static void main(String[] a) throws Exception {
        Path in = Paths.get(a[0]), out = Paths.get(a[1]); byte[] helper = Files.readAllBytes(Paths.get(a[2]));
        int[] n = {0};
        try (ZipInputStream zi = new ZipInputStream(Files.newInputStream(in)); ZipOutputStream zo = new ZipOutputStream(Files.newOutputStream(out))) {
            ZipEntry e;
            while ((e = zi.getNextEntry()) != null) {
                byte[] b = zi.readAllBytes();
                if (e.getName().equals("com/reandroid/arsc/item/SyncDecode.class")) continue;
                if (e.getName().equals("com/reandroid/arsc/item/StringItem.class")) {
                    ClassReader cr = new ClassReader(b);
                    ClassWriter cw = new ClassWriter(cr, 0);
                    cr.accept(new ClassVisitor(Opcodes.ASM9, cw) {
                        @Override public MethodVisitor visitMethod(int acc, String name, String desc, String sig, String[] ex) {
                            return new MethodVisitor(Opcodes.ASM9, super.visitMethod(acc, name, desc, sig, ex)) {
                                @Override public void visitMethodInsn(int op, String owner, String mname, String mdesc, boolean itf) {
                                    if (op == Opcodes.INVOKEVIRTUAL && owner.equals("java/nio/charset/CharsetDecoder") && mname.equals("decode")
                                            && mdesc.equals("(Ljava/nio/ByteBuffer;)Ljava/nio/CharBuffer;")) {
                                        n[0]++;
                                        super.visitMethodInsn(Opcodes.INVOKESTATIC, "com/reandroid/arsc/item/SyncDecode", "decode",
                                            "(Ljava/nio/charset/CharsetDecoder;Ljava/nio/ByteBuffer;)Ljava/nio/CharBuffer;", false);
                                    } else super.visitMethodInsn(op, owner, mname, mdesc, itf);
                                }
                            };
                        }
                    }, 0);
                    b = cw.toByteArray();
                }
                ZipEntry o = new ZipEntry(e.getName()); o.setTime(e.getTime());
                zo.putNextEntry(o); zo.write(b); zo.closeEntry();
            }
            ZipEntry h = new ZipEntry("com/reandroid/arsc/item/SyncDecode.class");
            zo.putNextEntry(h); zo.write(helper); zo.closeEntry();
        }
        if (n[0] != 2) throw new IllegalStateException("expected 2 decode calls, patched " + n[0]);
        System.out.println("patched " + n[0]);
    }
}
