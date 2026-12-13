package cn.hongguo.tv.account;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.test.InstrumentationTestCase;
import org.json.JSONObject;

/** Creates an undisplayed anonymous ticket and polls once; never confirms or saves a login. */
public final class QrAnonymousLiveDeviceTest extends InstrumentationTestCase {
    public void testOfficialQrCreationAndUnscannedPollPreserveAnonymousAccount() throws Exception {
        Context context = getInstrumentation().getTargetContext();
        assertTrue(context.getPackageName().endsWith(".qa"));
        Account before = Account.load(context);
        assertFalse("Use an anonymous QA app", before.loggedIn());
        OfficialQrTransport transport = new OfficialQrTransport();
        try {
            QrLoginManager.Ticket ticket = transport.create();
            assertNotNull("The official service returned no ticket", ticket);
            assertNotNull("The official service returned no image", ticket.image);
            assertTrue("The official ticket has expired", ticket.expiresAt > System.currentTimeMillis());
            Bitmap image = BitmapFactory.decodeByteArray(ticket.image, 0, ticket.image.length);
            assertNotNull("The official QR image cannot be decoded", image);
            assertTrue(image.getWidth() > 0 && image.getHeight() > 0);
            image.recycle();
            JSONObject response = transport.poll(ticket);
            String status = response.optString("status", "");
            assertTrue("An undisplayed QR ticket did not remain unscanned", "new".equals(status) || "1".equals(status));
            Bundle evidence = new Bundle();
            evidence.putBoolean("officialQrCreated", true);
            evidence.putBoolean("officialQrImageDecoded", true);
            evidence.putBoolean("officialPollUnscanned", true);
            getInstrumentation().sendStatus(2, evidence);
        } catch (QrLoginManager.QrException failure) {
            Bundle evidence = new Bundle(); evidence.putString("qrDiagnostic", failure.code);
            getInstrumentation().sendStatus(2, evidence);
            throw failure;
        } finally {
            transport.close();
            assertEquals("A read-only QR probe changed the account", before.sessionIdentity(), Account.load(context).sessionIdentity());
            assertFalse(Account.load(context).loggedIn());
        }
    }
}
