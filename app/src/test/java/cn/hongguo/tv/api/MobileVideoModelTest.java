package cn.hongguo.tv.api;

import org.junit.Test;
import org.json.JSONObject;
import static org.junit.Assert.*;

public class MobileVideoModelTest {
    @Test public void requestedVideoIsReadFromTheBatchGetModelMap()throws Exception{
        JSONObject target=new JSONObject().put("marker","requested");
        JSONObject other=new JSONObject().put("marker","other");
        JSONObject models=new JSONObject()
            .put("requested-video",new JSONObject().put("video_model",target.toString()))
            .put("other-video",new JSONObject().put("video_model",other));
        JSONObject response=new JSONObject().put("code",0)
            .put("data",new JSONObject().put("video_model_data",models));
        JSONObject selected=Api.findVideoModel(response,"requested-video");
        assertNotNull("The ordinary batch GET response must expose the requested model",selected);
        assertEquals("requested",selected.getString("marker"));
        assertNull(Api.findVideoModel(response,"missing-video"));
    }

    @Test public void requestedVideoIsReadFromTheOfficialContentTypeBucket()throws Exception{
        JSONObject target=new JSONObject().put("marker","requested");
        JSONObject other=new JSONObject().put("marker","other");
        JSONObject bucket=new JSONObject().put("12345678",new JSONObject().put("video_model",target.toString()))
            .put("87654321",new JSONObject().put("video_model",other.toString()));
        JSONObject response=new JSONObject().put("data",new JSONObject().put("1004",bucket));
        assertEquals("requested",Api.findVideoModel(response,"12345678").getString("marker"));
        assertNull(Api.findVideoModel(response,"99999999"));
    }

    @Test public void failedBusinessResponseCannotExposeAPlayableModel()throws Exception{
        JSONObject model=new JSONObject().put("video_list",new org.json.JSONArray().put(new JSONObject()));
        JSONObject data=new JSONObject().put("video_model",model);
        for(Object code:new Object[]{403,8,1001,110001,"403","invalid",JSONObject.NULL,0.5}){
            JSONObject response=new JSONObject().put("code",code).put("data",data);
            assertNull("A failed or malformed business status must not yield a model",Api.findVideoModel(response,"requested-video"));
            assertEquals(0,Api.trackCount(response));
        }
        assertSame(model,Api.findVideoModel(new JSONObject().put("code","0").put("data",data),"requested-video"));
    }

    @Test public void trackCountUsesTheOnlyVideoInEachSupportedResponseShape()throws Exception{
        JSONObject model=new JSONObject().put("video_list",new org.json.JSONArray()
            .put(new JSONObject()).put(new JSONObject()));
        JSONObject entry=new JSONObject().put("video_model",model.toString());
        JSONObject models=new JSONObject().put("requested-video",entry);
        for(JSONObject data:new JSONObject[]{entry,models,
                new JSONObject().put("video_model_data",models),new JSONObject().put("1004",models)}){
            JSONObject response=new JSONObject().put("code",0).put("data",data);
            assertEquals("The caller sends one VID and needs its actual track count",2,Api.trackCount(response));
        }
    }

    @Test public void trackCountRecognizesTheObjectTrackListAcceptedByThePlayer()throws Exception{
        JSONObject tracks=new JSONObject().put("video_1",new JSONObject())
            .put("video_2",new JSONObject()).put("invalid","not-a-track");
        JSONObject model=new JSONObject().put("video_list",tracks);
        JSONObject response=new JSONObject().put("code",0)
            .put("data",new JSONObject().put("video_model",model));
        assertEquals(2,Api.trackCount(response));
    }

    @Test public void explicitVideoCannotFallThroughToAModelForAnotherVideo()throws Exception{
        JSONObject other=new JSONObject().put("video_id","other-video").put("marker","other");
        JSONObject map=new JSONObject().put("other-video",new JSONObject().put("video_model",other))
            .put("video_model",other);
        for(JSONObject data:new JSONObject[]{map,new JSONObject().put("video_model_data",map),
                new JSONObject().put("1004",map)}){
            assertNull(Api.findVideoModel(new JSONObject().put("code",0).put("data",data),"requested-video"));
        }
    }

    @Test public void missingMapKeyCannotUseAnUnlabelledSiblingModel()throws Exception{
        JSONObject model=new JSONObject().put("marker","unbound");
        JSONObject models=new JSONObject().put("other-video",new JSONObject().put("video_model",model))
            .put("video_model",model);
        for(JSONObject data:new JSONObject[]{models,new JSONObject().put("video_model_data",models),
                new JSONObject().put("1004",models)}){
            assertNull("A known model map must resolve the exact VID",Api.findVideoModel(
                new JSONObject().put("code",0).put("data",data),"missing-video"));
        }
    }

    @Test public void stringAndObjectModelsRemainReadableInEverySupportedShape()throws Exception{
        JSONObject model=new JSONObject().put("video_id","requested-video").put("marker","requested");
        for(Object raw:new Object[]{model,model.toString()}){
            JSONObject entry=new JSONObject().put("video_model",raw);
            JSONObject models=new JSONObject().put("requested-video",entry)
                .put("other-video",new JSONObject().put("video_model",new JSONObject().put("marker","other")));
            for(JSONObject data:new JSONObject[]{entry,models,new JSONObject().put("video_model_data",models),
                    new JSONObject().put("1004",models)}){
                JSONObject selected=Api.findVideoModel(new JSONObject().put("code",0).put("data",data),"requested-video");
                assertNotNull(selected);
                assertEquals("requested",selected.getString("marker"));
            }
        }
    }

    @Test public void absentVideoDoesNotSelectOneOfSeveralModels()throws Exception{
        JSONObject model=new JSONObject().put("video_list",new org.json.JSONArray().put(new JSONObject()));
        JSONObject models=new JSONObject()
            .put("first-video",new JSONObject().put("video_model",model))
            .put("second-video",new JSONObject().put("video_model",model));
        for(JSONObject data:new JSONObject[]{models,new JSONObject().put("video_model_data",models),
                new JSONObject().put("1004",models)}){
            JSONObject response=new JSONObject().put("code",0).put("data",data);
            assertNull(Api.findVideoModel(response,null));
            assertEquals(0,Api.trackCount(response));
        }
    }

    @Test public void malformedOrEmptyModelsDoNotBorrowFromAnotherVideo()throws Exception{
        for(Object raw:new Object[]{JSONObject.NULL,"","{","[]",42,new org.json.JSONArray()}){
            JSONObject entry=new JSONObject().put("video_model",raw);
            JSONObject models=new JSONObject().put("requested-video",entry)
                .put("other-video",new JSONObject().put("video_model",new JSONObject().put("marker","other")));
            for(JSONObject data:new JSONObject[]{entry,models,new JSONObject().put("video_model_data",models),
                    new JSONObject().put("1004",models)}){
                JSONObject response=new JSONObject().put("code",0).put("data",data);
                assertNull(Api.findVideoModel(response,"requested-video"));
                assertEquals(0,Api.trackCount(response));
            }
        }
        assertNull(Api.findVideoModel(null,"requested-video"));
        assertNull(Api.findVideoModel(new JSONObject(),"requested-video"));
        assertNull(Api.findVideoModel(new JSONObject().put("data","invalid"),"requested-video"));
    }

    @Test public void malformedKnownEnvelopeDoesNotFallBackToADirectModel()throws Exception{
        for(String envelope:new String[]{"video_model_data","1004"}){
            for(Object raw:new Object[]{JSONObject.NULL,"invalid",new org.json.JSONArray()}){
                JSONObject data=new JSONObject().put(envelope,raw)
                    .put("video_model",new JSONObject().put("marker","unbound"));
                JSONObject response=new JSONObject().put("code",0).put("data",data);
                assertNull(Api.findVideoModel(response,"requested-video"));
                assertNull(Api.findVideoModel(response,null));
            }
        }
    }

    @Test public void requestItemIdentityIsNotTheEmbeddedMediaVideoIdentity()throws Exception{
        for(String identityField:new String[]{"vid","video_id"}){
            for(boolean conflictInsideModel:new boolean[]{false,true}){
                JSONObject model=new JSONObject().put("video_list",new org.json.JSONArray().put(new JSONObject()));
                JSONObject entry=new JSONObject().put("video_model",model);
                (conflictInsideModel?model:entry).put(identityField,"other-video");
                JSONObject models=new JSONObject().put("requested-video",entry);
                for(JSONObject data:new JSONObject[]{models,new JSONObject().put("video_model_data",models),
                        new JSONObject().put("1004",models)}){
                    JSONObject response=new JSONObject().put("code",0).put("data",data);
                    assertSame("The exact outer map key binds the response; media IDs are another namespace",
                        model,Api.findVideoModel(response,"requested-video"));
                    assertEquals(1,Api.trackCount(response));
                }
            }
        }
    }
    @Test public void singleGetAcceptsMediaLevelVideoIdDifferentFromTheRequestedItemId()throws Exception{
        JSONObject model=new JSONObject().put("video_id","v02-test-media")
            .put("vid","v02-test-media").put("video_list",new org.json.JSONArray().put(new JSONObject()));
        JSONObject response=new JSONObject().put("code",0)
            .put("data",new JSONObject().put("video_model",model.toString()));
        assertEquals("v02-test-media",Api.findVideoModel(response,"requested-item").getString("video_id"));
        assertEquals(1,Api.trackCount(response));
    }

    @Test public void playerQueryGainsManifestVersionCodeOnlyForPlayerRoutes()throws Exception{
        java.util.LinkedHashMap<String,String> base=new java.util.LinkedHashMap<>();
        base.put("aid","8662");base.put("version_code","74332");
        String player=Api.playerQuery(base,"/novel/player/multi_video_model/player/v1",null);
        assertTrue(player.contains("manifest_version_code=74332"));
        String other=Api.playerQuery(base,"/reading/bookapi/bookmall/tab/v",null);
        assertFalse(other.contains("manifest_version_code"));
    }
    @Test public void playerQueryPreservesExistingManifestVersionCode()throws Exception{
        java.util.LinkedHashMap<String,String> base=new java.util.LinkedHashMap<>();
        base.put("version_code","74332");
        java.util.LinkedHashMap<String,String> extra=new java.util.LinkedHashMap<>();
        extra.put("manifest_version_code","111");
        String query=Api.playerQuery(base,"/novel/player/video_model/v1",extra);
        assertTrue(query.contains("manifest_version_code=111"));
        assertFalse(query.contains("manifest_version_code=74332"));
    }

    @Test public void inlineModelsUnderDataOrExactVideoIdAreAccepted() throws Exception {
        JSONObject model = new JSONObject().put("video_list", new org.json.JSONArray()
                .put(new JSONObject().put("main_url", "https://cdn.example/v.mp4")));
        JSONObject inline = new JSONObject().put("code", 0).put("data", model);
        assertNotNull(Api.findVideoModel(inline, "requested-video"));
        assertEquals(1, Api.trackCount(inline));
        JSONObject byId = new JSONObject().put("code", 0)
                .put("data", new JSONObject().put("requested-video", model));
        assertSame(model, Api.findVideoModel(byId, "requested-video"));
        assertNull(Api.findVideoModel(byId, "other-video"));
        assertEquals(1, Api.trackCount(byId));
    }

    @Test public void uppercaseCodeEnvelopeUsesTheSameSuccessRule() throws Exception {
        JSONObject model = new JSONObject().put("video_list", new org.json.JSONArray().put(new JSONObject()));
        JSONObject success = new JSONObject().put("Code", 0)
                .put("data", new JSONObject().put("video_model", model));
        assertSame(model, Api.findVideoModel(success, "requested-video"));
        for (Object code : new Object[]{403, "8", 1001, "invalid"}) {
            JSONObject failed = new JSONObject().put("Code", code)
                    .put("data", new JSONObject().put("video_model", model));
            assertNull(Api.findVideoModel(failed, "requested-video"));
            assertEquals(0, Api.trackCount(failed));
        }
    }

    @Test public void nestedVideoModelWrapperIsUnwrappedWithoutAcceptingEmptyValues() throws Exception {
        JSONObject inner = new JSONObject().put("video_list", new org.json.JSONArray().put(new JSONObject()));
        JSONObject wrapped = new JSONObject().put("video_model", inner.toString());
        JSONObject response = new JSONObject().put("code", 0)
                .put("data", new JSONObject().put("video_model", wrapped));
        assertEquals(inner.toString(), Api.findVideoModel(response, "requested-video").toString());
        assertEquals(0, Api.trackCount(new JSONObject().put("code", 0)
                .put("data", new JSONObject().put("video_model", new JSONObject()))));
    }
}
