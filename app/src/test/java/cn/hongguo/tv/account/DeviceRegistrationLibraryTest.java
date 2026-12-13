package cn.hongguo.tv.account;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.util.Arrays;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.*;

/** Packaged binary/JNI checks only. No native execution or registration requests. */
public class DeviceRegistrationLibraryTest {
    @Rule public TemporaryFolder files = new TemporaryFolder(new File("build"));

    @Test public void bothUnmodifiedLibrariesHaveTheVerifiedAbiSpecificFingerprint() throws Exception {
        File arm64 = library(true), arm32 = library(false);
        assertTrue(DeviceRegistration.libraryIntegrityVerified(arm64, true));
        assertTrue(DeviceRegistration.libraryIntegrityVerified(arm32, false));
        assertFalse(DeviceRegistration.libraryIntegrityVerified(arm64, false));
        assertFalse(DeviceRegistration.libraryIntegrityVerified(arm32, true));
        assertEquals(183, machine(Files.readAllBytes(arm64.toPath())));
        assertEquals(40, machine(Files.readAllBytes(arm32.toPath())));
    }

    @Test public void aMissingOrCorruptedLibraryCannotSupplyARegistrar() throws Exception {
        File missing = new File(files.newFolder(), "libEncryptor.so");
        assertFalse(DeviceRegistration.libraryIntegrityVerified(missing, false));
        assertFalse(DeviceRegistration.libraryIntegrityVerified(missing, true));
        for (boolean process64 : new boolean[]{false, true}) {
            byte[] data = Files.readAllBytes(library(process64).toPath());
            data[data.length / 2] ^= 1;
            File damaged = files.newFile();
            try (FileOutputStream output = new FileOutputStream(damaged)) { output.write(data); }
            assertFalse(DeviceRegistration.libraryIntegrityVerified(damaged, process64));
            Arrays.fill(data, (byte) 0);
        }
    }

    @Test public void bothJniOwnersDeclareTheExactStaticNativeMethod() throws Exception {
        assertNative(com.bytedance.frameworks.encryptor.EncryptorUtil.class);
        assertNative(com.cmic.applog.encryptor.EncryptorUtil.class);
    }

    private static void assertNative(Class<?> owner) throws Exception {
        Method method = owner.getDeclaredMethod("ttEncrypt", byte[].class, int.class);
        assertEquals(byte[].class, method.getReturnType());
        assertTrue(Modifier.isPublic(method.getModifiers()));
        assertTrue(Modifier.isStatic(method.getModifiers()));
        assertTrue(Modifier.isNative(method.getModifiers()));
    }

    private static int machine(byte[] elf) {
        return (elf[18] & 255) | ((elf[19] & 255) << 8);
    }

    private static File library(boolean process64) throws Exception {
        File root = new File("src/main/jniLibs");
        if (!root.isDirectory()) root = new File("app/src/main/jniLibs");
        File[] directories = root.listFiles();
        assertNotNull("Repository native library directory must exist", directories);
        File selected = null;
        for (File directory : directories) {
            File candidate = new File(directory, "libEncryptor.so");
            if (!candidate.isFile()) continue;
            byte[] elf = Files.readAllBytes(candidate.toPath());
            assertTrue("Encryptor must be an ELF image", elf.length > 20 && elf[0] == 127
                    && elf[1] == 'E' && elf[2] == 'L' && elf[3] == 'F');
            if ((elf[4] == 2) == process64) {
                assertNull("Only one Encryptor library per process architecture is expected", selected);
                selected = candidate;
            }
        }
        assertNotNull("Verified Encryptor for the process architecture must be packaged", selected);
        return selected;
    }
}
