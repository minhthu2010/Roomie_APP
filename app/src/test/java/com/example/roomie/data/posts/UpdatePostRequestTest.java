package com.example.roomie.data.posts;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Arrays;

import okio.Buffer;

/** Body PATCH: trường không đặt thì bỏ qua, trường clear() thì gửi null thật. */
public class UpdatePostRequestTest {

    private static String json(PostModels.UpdatePostRequest req) throws Exception {
        Buffer buffer = new Buffer();
        // Đúng cách app tạo body PATCH (PostFlowActivity, MyPostDetailActivity)
        PostModels.UpdatePostRequest.bodyOf(req.toJson()).writeTo(buffer);
        return buffer.readUtf8();
    }

    @Test
    public void unsetFieldsAreOmitted() throws Exception {
        PostModels.UpdatePostRequest req = new PostModels.UpdatePostRequest();
        req.title = "Phòng gần ĐH Bách Khoa";
        req.draftStep = 2;
        assertEquals("{\"title\":\"Phòng gần ĐH Bách Khoa\",\"draftStep\":2}", json(req));
    }

    @Test
    public void clearedFieldsAreSentAsNull() throws Exception {
        PostModels.UpdatePostRequest req = new PostModels.UpdatePostRequest();
        req.monthlyRent = 3_800_000L;
        req.amenityCodes = Arrays.asList("wifi", "balcony");
        req.clear("depositAmount").clear("areaM2");
        assertEquals("{\"monthlyRent\":3800000,\"amenityCodes\":[\"wifi\",\"balcony\"],"
                + "\"depositAmount\":null,\"areaM2\":null}", json(req));
    }

    @Test
    public void postKindIsSentWithSlots() throws Exception {
        PostModels.UpdatePostRequest req = new PostModels.UpdatePostRequest();
        req.postKind = "landlord";
        req.seekingRoommates = 50;
        assertEquals("{\"postKind\":\"landlord\",\"seekingRoommates\":50}", json(req));
    }

    @Test
    public void setValueWinsOverClear() throws Exception {
        PostModels.UpdatePostRequest req = new PostModels.UpdatePostRequest();
        req.smokingAllowed = false;
        req.clear("smokingAllowed");
        assertEquals("{\"smokingAllowed\":false}", json(req));
    }

    @Test
    public void occupationsAreAlwaysSentEvenWhenEmpty() throws Exception {
        PostModels.UpdatePostRequest req = new PostModels.UpdatePostRequest();
        req.preferredOccupations = Arrays.asList("student", "worker");
        assertEquals("{\"preferredOccupations\":[\"student\",\"worker\"]}", json(req));
        req.preferredOccupations = new java.util.ArrayList<>(); // "Không yêu cầu"
        assertEquals("{\"preferredOccupations\":[]}", json(req));
    }
}
