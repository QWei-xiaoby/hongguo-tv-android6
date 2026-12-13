package cn.hongguo.tv.account;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.*;

public class ProgressContractTest {
    @Test public void topLevelErrorCannotConfirmHistoryEvenWithSuccessCodeOrMessage() throws Exception {
        for (Object code : new Object[]{403, "403", "invalid", JSONObject.NULL, false, 0.5}) {
            for (boolean explicitCode : new boolean[]{false, true}) {
                JSONObject response = new JSONObject().put("error_code", code).put("message", "success")
                        .put("data", new JSONObject().put("update_fail_datas", new JSONArray()));
                if (explicitCode) response.put("code", 0);
                assertFalse("An explicit error must preserve pending history",
                        ProgressContract.historyUpdateAccepted(response));
            }
        }
        for (Object code : new Object[]{0, "0"}) {
            JSONObject response = new JSONObject().put("code", 0).put("error_code", code)
                    .put("data", new JSONObject().put("update_fail_datas", new JSONArray()));
            assertTrue(ProgressContract.historyUpdateAccepted(response));
        }
    }

    @Test public void partialHistoryFailureCannotAcknowledgeTheUpload() throws Exception {
        JSONObject failedItem = new JSONObject().put("book_id_str", "12345678");
        JSONObject response = new JSONObject().put("code", 0).put("data",
                new JSONObject().put("update_fail_datas", new JSONArray().put(failedItem)));
        assertFalse("An item-level failure must keep the record eligible for retry",
                ProgressContract.historyUpdateAccepted(response));
    }

    @Test public void malformedHistoryDataCannotBeAcknowledged() throws Exception {
        for (Object data : new Object[]{"invalid", 42, false, new JSONArray()}) {
            JSONObject response = new JSONObject().put("code", 0).put("data", data);
            assertFalse("A present history payload must have the declared object shape",
                    ProgressContract.historyUpdateAccepted(response));
        }
    }

    @Test public void successTextCannotOverrideAnExplicitFailedOrMalformedStatus() throws Exception {
        for (Object code : new Object[]{403, 8, "403", "invalid", JSONObject.NULL, 0.5}) {
            JSONObject response = new JSONObject().put("code", code).put("message", "success")
                    .put("data", new JSONObject().put("update_fail_datas", new JSONArray()));
            assertFalse("An explicit status is authoritative", ProgressContract.historyUpdateAccepted(response));
        }
        for (Object code : new Object[]{403, "403", "invalid", JSONObject.NULL, 0.5}) {
            JSONObject response = new JSONObject().put("code", 0).put("data",
                    new JSONObject().put("error_code", code).put("update_fail_datas", new JSONArray()));
            assertFalse("A nested error cannot acknowledge history", ProgressContract.historyUpdateAccepted(response));
        }
    }

    @Test public void emptyFailureListAcceptsNumericAndStringSuccessCodes() throws Exception {
        for (Object code : new Object[]{0, "0"}) {
            JSONObject response = new JSONObject().put("code", code).put("data",
                    new JSONObject().put("error_code", code).put("update_fail_datas", new JSONArray()));
            assertTrue(ProgressContract.historyUpdateAccepted(response));
        }
    }

    @Test public void malformedFailureListsDoNotAcknowledgeHistory() throws Exception {
        for (Object failed : new Object[]{JSONObject.NULL, "", "[]", new JSONObject(), false, 0}) {
            JSONObject response = new JSONObject().put("code", 0)
                    .put("data", new JSONObject().put("update_fail_datas", failed));
            assertFalse(ProgressContract.historyUpdateAccepted(response));
        }
    }

    @Test public void omittedFailureListAndOmittedOrNullDataPreserveCompatibility() throws Exception {
        for (JSONObject response : new JSONObject[]{new JSONObject().put("code", 0),
                new JSONObject().put("code", 0).put("data", JSONObject.NULL),
                new JSONObject().put("code", 0).put("data", new JSONObject())}) {
            assertTrue(ProgressContract.historyUpdateAccepted(response));
        }
    }

    @Test public void messageOnlyAcknowledgementIsAcceptedOnlyWithoutAnExplicitCode() throws Exception {
        for (String message : new String[]{"success", "OK", "Success"}) {
            assertTrue(ProgressContract.historyUpdateAccepted(new JSONObject().put("message", message)));
        }
        assertFalse(ProgressContract.historyUpdateAccepted(null));
        assertFalse(ProgressContract.historyUpdateAccepted(new JSONObject()));
        assertFalse(ProgressContract.historyUpdateAccepted(new JSONObject().put("message", "pending")));
    }

    @Test public void resumeListIsNotMistakenForAHistoryAcknowledgement() throws Exception {
        JSONObject response = new JSONObject().put("code", 0)
                .put("data", new JSONArray().put(new JSONObject().put("book_id", "12345678")));
        assertFalse(ProgressContract.historyUpdateAccepted(response));
    }

    @Test public void checkingAcknowledgementDoesNotRewriteTheOriginalPayload() throws Exception {
        JSONObject response = new JSONObject().put("code", 0).put("data", new JSONObject()
                .put("update_fail_datas", new JSONArray().put(new JSONObject().put("book_id_str", "12345678"))));
        String before = response.toString();
        assertFalse(ProgressContract.historyUpdateAccepted(response));
        assertEquals(before, response.toString());
    }
}
