package cn.hongguo.tv.sign;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.*;

/** Cross-language golden vectors generated with the THL portable v5 reference. */
public final class PortableV5SignerGoldenTest {
    private static final String BASE = "https://api5-normal-sinfonlineb.fqnovel.com/novel/player/multi_video_model/v1/";
    private static final String DEVICE_ID = "1234567890123456";
    private static final long NOW = 1800000000000L;
    private static final String EXPECTED_BODY = "{\"biz_param\":{\"detail_page_version\":0,\"device_level\":3,\"disable_digg_stat\":false,\"need_all_video_definition\":true,\"need_mp4_align\":false,\"use_os_player\":false,\"use_server_dns\":false,\"video_platform\":1024},\"mixed_video_id_map\":{\"1004\":[\"7663495632371321880\"]}}";
    private static final String EXPECTED_URL = "https://api5-normal-sinfonlineb.fqnovel.com/novel/player/multi_video_model/v1/?ac=wifi&channel=update_64&aid=8662&app_name=novelread&version_code=73932&version_name=7.3.9.32&device_platform=android&os=android&ssmix=a&device_type=25053RT47C&device_brand=Redmi&language=zh&os_api=36&os_version=16&manifest_version_code=73932&resolution=1280*2772&dpi=520&update_version_code=73932&host_abi=arm64-v8a&dragon_device_type=phone&pv_player=73932&compliance_status=0&need_personal_recommend=1&player_so_load=1&is_android_pad_screen=0&iid=2345678901234567&device_id=1234567890123456&cdid=11111111-2222-4333-8444-555555555555&ts=1800000000&_rticket=1800000000003";
    private static final String[][] EXPECTED_QUERY = {
            {"ac", "wifi"},
            {"channel", "update_64"},
            {"aid", "8662"},
            {"app_name", "novelread"},
            {"version_code", "73932"},
            {"version_name", "7.3.9.32"},
            {"device_platform", "android"},
            {"os", "android"},
            {"ssmix", "a"},
            {"device_type", "25053RT47C"},
            {"device_brand", "Redmi"},
            {"language", "zh"},
            {"os_api", "36"},
            {"os_version", "16"},
            {"manifest_version_code", "73932"},
            {"resolution", "1280*2772"},
            {"dpi", "520"},
            {"update_version_code", "73932"},
            {"host_abi", "arm64-v8a"},
            {"dragon_device_type", "phone"},
            {"pv_player", "73932"},
            {"compliance_status", "0"},
            {"need_personal_recommend", "1"},
            {"player_so_load", "1"},
            {"is_android_pad_screen", "0"},
            {"iid", "2345678901234567"},
            {"device_id", "1234567890123456"},
            {"cdid", "11111111-2222-4333-8444-555555555555"},
    };
    private static final String[][] EXPECTED_HEADERS = {
            {"x-gorgon", "8404008040011e3c6266606fd2ecfc37255dfeb883b5f3fe296a"},
            {"x-khronos", "1800000000"},
            {"x-ladon", "a0nSAA=="},
            {"x-argus", "ANJJaw=="},
            {"x-helios", "AAAAgOldh6XkgPCcSOD+1hk6geYVwA9oX+NbtYeS3DNddvJe"},
            {"x-medusa", "BdJJay2ZBqFJp0QoP2fnRyK/hT1CQgABSgpiWlJCgMIIWK3TBwg6TVVW7pp091BUm/AXT6g6e7QuF/3YoglzoP8AkeHuQWep/cRYttx0yB69/E1/oNYjduH/CYQElb89nqIfE6xuNIDr5O3S8aBccRLUHsPdSttMnSbo+9tXo6o6geZ7oPDdBhU3sBZYmquoXYH+9TIxXbgnWA3zrxAdxa7YTDqOMgLb91ke/MgdGssJ2zVee9+rlnt9n07Gj+v/7/3//e/9/0JD"},
            {"x-ss-stub", "A86829F4DECE14FCC7C99AC0853B4D95"},
            {"x-ss-req-ticket", "1800000000003"},
    };

    private static final Object[][] FIXED_VECTORS = {
            {
                    "selector_0",
                    "THL_HT",
                    1800000000000L,
                    "https://api5-normal-sinfonlineb.fqnovel.com/novel/player/multi_video_model/v1/",
                    "aid=8662&device_id=1234567890123456&version_code=73932",
                    "eyJiaXpfcGFyYW0iOnsidmlkZW9fcGxhdGZvcm0iOjEwMjR9fQ==",
                    0,
                    "https://api5-normal-sinfonlineb.fqnovel.com/novel/player/multi_video_model/v1/?aid=8662&device_id=1234567890123456&version_code=73932&ts=1800000000&_rticket=1800000000000",
                    "x-gorgon=8404008040013e633c8a0618ea0efc37255dfeb883b5f3fe296e\nx-khronos=1800000000\nx-ladon=a0nSAA==\nx-argus=ANJJaw==\nx-helios=AAAAgOldh6XkgPCcSOD+1hk6geYVwA9oX+NbtYeS3DNddvJe\nx-medusa=BdJJay2ZBqFJp0QoP2fnRyK/hT1CQgABfQpCUlJKAaMEmG17GBCI/E27j3Xac/uFyGEtTPqvReyhOyy7lkStGX2lOckH73vZ2YNL2fosVQrpCkzBBM3WIhZEgCFGhOTQLJQ9BUKP5dOOYBa4PVzXl76VYPGCwkQ+N8NDBK9htvxmOfSjdJr6kYxowVszim7tesGLlk6QeJ8fq2o2Tn/gVZgsPgUI3FTF9xk+/NgZmssJmxVea98rlns9v07Wi5H97v3f/f/9/0BC\nx-ss-req-ticket=1800000000000\nx-ss-stub=A6EEAF80FDAD6B40946CB8756B4B08E5"
            },
            {
                    "selector_2",
                    "THL_HT",
                    1800000000006L,
                    "https://api5-normal-sinfonlineb.fqnovel.com/novel/player/multi_video_model/v1/",
                    "aid=8662&device_id=1234567890123456&version_code=73932",
                    "eyJiaXpfcGFyYW0iOnsidmlkZW9fcGxhdGZvcm0iOjEwMjR9fQ==",
                    2,
                    "https://api5-normal-sinfonlineb.fqnovel.com/novel/player/multi_video_model/v1/?aid=8662&device_id=1234567890123456&version_code=73932&ts=1800000000&_rticket=1800000000006",
                    "x-gorgon=8404008040015b530c950618ea0efc37255dfeb883b5f3fe29c8\nx-khronos=1800000000\nx-ladon=a0nSAA==\nx-argus=ANJJaw==\nx-helios=AAAAgOldh6XkgPCcSOD+1hk6geYVwA9oX+NbtYeS3DNddvJe\nx-medusa=BdJJay2ZBqFJp0QoP2fnRyK/hT1CQgABoIpCQlJKgBUOGKqsdTNdOyR30QuLfiR8vouM87Amw0fpPg+1+9Xe8cm4J7/y7hezSW3OoWrMs4kYVv1SyS164Ydvb2318X+VCrQaFP/9JWfq3xQtl7w2OiNS2K/oTw7vzhtvzOXLWeOrfJkP7pKwzynX+uylpwKCojVoQApDPGnmij15sBs2f3PGU/SnmQBl91k+/NgdGssJ2zVee9+rlnt9n07Wj3f97r3f9e/5f0BC\nx-ss-req-ticket=1800000000006\nx-ss-stub=A6EEAF80FDAD6B40946CB8756B4B08E5"
            },
            {
                    "selector_3",
                    "THL_HT",
                    1800000000007L,
                    "https://api5-normal-sinfonlineb.fqnovel.com/novel/player/multi_video_model/v1/",
                    "aid=8662&device_id=1234567890123456&version_code=73932",
                    "eyJiaXpfcGFyYW0iOnsidmlkZW9fcGxhdGZvcm0iOjEwMjR9fQ==",
                    3,
                    "https://api5-normal-sinfonlineb.fqnovel.com/novel/player/multi_video_model/v1/?aid=8662&device_id=1234567890123456&version_code=73932&ts=1800000000&_rticket=1800000000007",
                    "x-gorgon=840400804001ca4ec72b0618ea0efc37255dfeb883b5f3fe2941\nx-khronos=1800000000\nx-ladon=a0nSAA==\nx-argus=ANJJaw==\nx-helios=AAAAgOldh6XkgPCcSOD+1hk6geYVwA9oX+NbtYeS3DNddvJe\nx-medusa=BdJJay2ZBqFJp0QoP2fnRyK/hT1CQgABWwpCQmJGAOkG2OeZFkewUoDxzv9vTZCMP4ledZKIFQe45Io++LRJpBolvbbgdNHjAb/iQMFvxEPQmqEv/v15tznu3LiGMchm7lZLPYEhQWD+JMUaz5W3WyljfVqQtVGHSMczSt242sxCIAM3saD+T/7h0arsO2yDZ/is9NL1dbIc63sxf0ciXRlYHijq9gjx9lk+/NgdmskJmzVea9+rlHo9n0bGj+X/7r3f9e/5/0BD\nx-ss-req-ticket=1800000000007\nx-ss-stub=A6EEAF80FDAD6B40946CB8756B4B08E5"
            },
            {
                    "selector_5",
                    "THL_HT",
                    1800000000021L,
                    "https://api5-normal-sinfonlineb.fqnovel.com/novel/player/multi_video_model/v1/",
                    "aid=8662&device_id=1234567890123456&version_code=73932",
                    "eyJiaXpfcGFyYW0iOnsidmlkZW9fcGxhdGZvcm0iOjEwMjR9fQ==",
                    5,
                    "https://api5-normal-sinfonlineb.fqnovel.com/novel/player/multi_video_model/v1/?aid=8662&device_id=1234567890123456&version_code=73932&ts=1800000000&_rticket=1800000000021",
                    "x-gorgon=840400804001fcb2bef90618ea0efc37255dfeb883b5f3fe292d\nx-khronos=1800000000\nx-ladon=a0nSAA==\nx-argus=ANJJaw==\nx-helios=AAAAgOldh6XkgPCcSOD+1hk6geYVwA9oX+NbtYeS3DNddvJe\nx-medusa=BdJJay2ZBqFJp0QoP2fnRyK/hT1CQgABWcpiSmJGAOIFmFtNveoqIZYKCOPlnRH6vsXZ1sokWZfV6aHpnz50zzCHpokyukQVapI+SuXVfBCglhbfwvDdrWRYl46iuvlmrRarO3G43WWzW8qfmK71NIFLdct0DwiZ5675ClWwAgT9UzzXz+8aJ0hy9DEdUVtGMuthsenosgCyfbN1mgPDh+TVXX/VSzKu9xke/NgdmskImzVea9srlHs9v0bGj2H/7/3/9e/5f0JC\nx-ss-req-ticket=1800000000021\nx-ss-stub=A6EEAF80FDAD6B40946CB8756B4B08E5"
            },
            {
                    "selector_6",
                    "THL_HT",
                    1800000000001L,
                    "https://api5-normal-sinfonlineb.fqnovel.com/novel/player/multi_video_model/v1/",
                    "aid=8662&device_id=1234567890123456&version_code=73932",
                    "eyJiaXpfcGFyYW0iOnsidmlkZW9fcGxhdGZvcm0iOjEwMjR9fQ==",
                    6,
                    "https://api5-normal-sinfonlineb.fqnovel.com/novel/player/multi_video_model/v1/?aid=8662&device_id=1234567890123456&version_code=73932&ts=1800000000&_rticket=1800000000002",
                    "x-gorgon=84040080400186eda8ca0618ea0efc37255dfeb883b5f3fe2973\nx-khronos=1800000000\nx-ladon=a0nSAA==\nx-argus=ANJJaw==\nx-helios=AAAAgOldh6XkgPCcSOD+1hk6geYVwA9oX+NbtYeS3DNddvJe\nx-medusa=BdJJay2ZBqFJp0QoP2fnRyK/hT1CQgABckoiQmJOgY0O2ImHC6Ab+NnPxFnkqlq3qho3RmB4sBrxTcgPJ81C6UWAaD0h/iXOty3aQ4F4HbTF1axV0H8+A2XkV+05ktBHLH9NZEm8xbs9G3wqR63ebvi+Yd6o9IMs951ws3FOIaHgbtNDAjEBIWDBcl6IXNl0A7Jf6dnW9KhLu60W2++Cizw42P8RnhMF91k+9NgZGssJmxVWe98rlHp9v07Wi4f97/3f/f/9f0BC\nx-ss-req-ticket=1800000000002\nx-ss-stub=A6EEAF80FDAD6B40946CB8756B4B08E5"
            },
            {
                    "selector_8",
                    "THL_HT",
                    1800000000010L,
                    "https://api5-normal-sinfonlineb.fqnovel.com/novel/player/multi_video_model/v1/",
                    "aid=8662&device_id=1234567890123456&version_code=73932",
                    "eyJiaXpfcGFyYW0iOnsidmlkZW9fcGxhdGZvcm0iOjEwMjR9fQ==",
                    8,
                    "https://api5-normal-sinfonlineb.fqnovel.com/novel/player/multi_video_model/v1/?aid=8662&device_id=1234567890123456&version_code=73932&ts=1800000000&_rticket=1800000000010",
                    "x-gorgon=8404008040012e61e9790618ea0efc37255dfeb883b5f3fe2966\nx-khronos=1800000000\nx-ladon=a0nSAA==\nx-argus=ANJJaw==\nx-helios=AAAAgOldh6XkgPCcSOD+1hk6geYVwA9oX+NbtYeS3DNddvJe\nx-medusa=BdJJay2ZBqFJp0QoP2fnRyK/hT1CQgAB2IoCQmJKAeUHmHkXWAYIyn9cgbDm8ePDkWmzKBf0Qjk59vuI7honf9YOzwHPUWa3mCuKHTOmCWS9lCaV8CYUg/yM6vDmZ+tFle4l/70KlN8hFxgN0u75mOEkrS4jEKP3mLkXbUABirfZi/MgCQzTSnjQ0bt0bChAT6RLz3xM0KA5mtEh/gxUeIrtwHse6Ur+91k+/NgdGssI2xVee9urlHs9n07Gi7L/7/3/9f/9/0JC\nx-ss-req-ticket=1800000000010\nx-ss-stub=A6EEAF80FDAD6B40946CB8756B4B08E5"
            },
            {
                    "selector_9",
                    "THL_HT",
                    1800000000008L,
                    "https://api5-normal-sinfonlineb.fqnovel.com/novel/player/multi_video_model/v1/",
                    "aid=8662&device_id=1234567890123456&version_code=73932",
                    "eyJiaXpfcGFyYW0iOnsidmlkZW9fcGxhdGZvcm0iOjEwMjR9fQ==",
                    9,
                    "https://api5-normal-sinfonlineb.fqnovel.com/novel/player/multi_video_model/v1/?aid=8662&device_id=1234567890123456&version_code=73932&ts=1800000000&_rticket=1800000000009",
                    "x-gorgon=840400804001816b0eda0618ea0efc37255dfeb883b5f3fe2993\nx-khronos=1800000000\nx-ladon=a0nSAA==\nx-argus=ANJJaw==\nx-helios=AAAAgOldh6XkgPCcSOD+1hk6geYVwA9oX+NbtYeS3DNddvJe\nx-medusa=BdJJay2ZBqFJp0QoP2fnRyK/hT1CQgABGYoCWkJKAAUH2AgWJseV6WsX0mmnAGLc2BzWnnXssYSYYl4aBcIYLEwDWFKqp7Xh7VjtzrD2aacC6nKJvFn6N4HvcRS4ZZz21OUeZAg2wgmlQST+SYE9GSHjcbKLSYGZydED/YAPCrkpCo+0GWCw/TgpXqZ7n0w0pdyi1HlhxyeYI2U9GI/CCxHyU+inukX39lk+/MgZGskJ2zVWe9srlHs9n07Wj9H/773f/f/9/0JD\nx-ss-req-ticket=1800000000009\nx-ss-stub=A6EEAF80FDAD6B40946CB8756B4B08E5"
            },
            {
                    "selector_11",
                    "THL_HT",
                    1800000000003L,
                    "https://api5-normal-sinfonlineb.fqnovel.com/novel/player/multi_video_model/v1/",
                    "aid=8662&device_id=1234567890123456&version_code=73932",
                    "eyJiaXpfcGFyYW0iOnsidmlkZW9fcGxhdGZvcm0iOjEwMjR9fQ==",
                    11,
                    "https://api5-normal-sinfonlineb.fqnovel.com/novel/player/multi_video_model/v1/?aid=8662&device_id=1234567890123456&version_code=73932&ts=1800000000&_rticket=1800000000004",
                    "x-gorgon=840400804001e43711b20618ea0efc37255dfeb883b5f3fe2935\nx-khronos=1800000000\nx-ladon=a0nSAA==\nx-argus=ANJJaw==\nx-helios=AAAAgOldh6XkgPCcSOD+1hk6geYVwA9oX+NbtYeS3DNddvJe\nx-medusa=BdJJay2ZBqFJp0QoP2fnRyK/hT1CQgABxspiQmJCAFwMWB9ZCEfyXJcbpdap2a/X9oB+ZEr/NpUqEshcHdzACPSujLjRc6g13oESi59Y6ylWUgUR23qyahKwRWCXxbhxxqDm3y0mdcQWUVe0vFAWkU5gQhS/ituA+inS2ogiS9hha37t3B2eNV3EdWNO7UwIOfp0k/O2fbzEz0qOjepdTVwbwBUwZmlK91ke9MgZGssJmzVea9urlHt9n0bGi5n97r3//e/5f0JC\nx-ss-req-ticket=1800000000004\nx-ss-stub=A6EEAF80FDAD6B40946CB8756B4B08E5"
            },
            {
                    "selector_12",
                    "THL_HT",
                    1800000000024L,
                    "https://api5-normal-sinfonlineb.fqnovel.com/novel/player/multi_video_model/v1/",
                    "aid=8662&device_id=1234567890123456&version_code=73932",
                    "eyJiaXpfcGFyYW0iOnsidmlkZW9fcGxhdGZvcm0iOjEwMjR9fQ==",
                    12,
                    "https://api5-normal-sinfonlineb.fqnovel.com/novel/player/multi_video_model/v1/?aid=8662&device_id=1234567890123456&version_code=73932&ts=1800000000&_rticket=1800000000024",
                    "x-gorgon=840400804001f6f8b2480618ea0efc37255dfeb883b5f3fe297d\nx-khronos=1800000000\nx-ladon=a0nSAA==\nx-argus=ANJJaw==\nx-helios=AAAAgOldh6XkgPCcSOD+1hk6geYVwA9oX+NbtYeS3DNddvJe\nx-medusa=BdJJay2ZBqFJp0QoP2fnRyK/hT1CQgABdApiSlJGgZ4KGO2rqkzdIO7YdEl0ywGEXhw3ErInCAzoA8av4J/5DDFQBtfA0hS5rAYaPYIKfTlo+TfsKhFqD/IAn/8BSI9JiDavchdIMLq/CEXzcMkmix7q5rYu5BnwO7fl7UZN/lw7PQHASOLVUq5wYoYunQ/nZPfcOZcvHEq+pV0yEJ2JZbYN6ZMmaGGj9lk+/NgdmskI2xVWa9srlnt9n0bGi0H/7/3/9e/5/0JD\nx-ss-req-ticket=1800000000024\nx-ss-stub=A6EEAF80FDAD6B40946CB8756B4B08E5"
            },
            {
                    "selector_14",
                    "THL_HT",
                    1800000000018L,
                    "https://api5-normal-sinfonlineb.fqnovel.com/novel/player/multi_video_model/v1/",
                    "aid=8662&device_id=1234567890123456&version_code=73932",
                    "eyJiaXpfcGFyYW0iOnsidmlkZW9fcGxhdGZvcm0iOjEwMjR9fQ==",
                    14,
                    "https://api5-normal-sinfonlineb.fqnovel.com/novel/player/multi_video_model/v1/?aid=8662&device_id=1234567890123456&version_code=73932&ts=1800000000&_rticket=1800000000020",
                    "x-gorgon=840400804001988dfaf40618ea0efc37255dfeb883b5f3fe290b\nx-khronos=1800000000\nx-ladon=a0nSAA==\nx-argus=ANJJaw==\nx-helios=AAAAgOldh6XkgPCcSOD+1hk6geYVwA9oX+NbtYeS3DNddvJe\nx-medusa=BdJJay2ZBqFJp0QoP2fnRyK/hT1CQgAB64piQnJCAbIFWGUrWs5oE+Bv+ot4YQkS0iIth9SYsljQiKWwuUnpOg1XOKWlJpdzSmWNay0sSvbYs9GOs7v1G8jDx/wxRQcOe6BvWhZ4vj4JeWbdZmPZHOTIzEk785SRqtRumDYdjOXZm3HsqU252pc3ENr+58Y45nyLG5TtEmG9KJQcgHoaRyo3tFJQAN1m9hk+/MgdGskI2xVee9urlHt9v0bWj8b97/3f9e/5/0JC\nx-ss-req-ticket=1800000000020\nx-ss-stub=A6EEAF80FDAD6B40946CB8756B4B08E5"
            },
            {
                    "selector_15",
                    "THL_HT",
                    1800000000035L,
                    "https://api5-normal-sinfonlineb.fqnovel.com/novel/player/multi_video_model/v1/",
                    "aid=8662&device_id=1234567890123456&version_code=73932",
                    "eyJiaXpfcGFyYW0iOnsidmlkZW9fcGxhdGZvcm0iOjEwMjR9fQ==",
                    15,
                    "https://api5-normal-sinfonlineb.fqnovel.com/novel/player/multi_video_model/v1/?aid=8662&device_id=1234567890123456&version_code=73932&ts=1800000000&_rticket=1800000000036",
                    "x-gorgon=840400804001de129ef80618ea0efc37255dfeb883b5f3fe2969\nx-khronos=1800000000\nx-ladon=a0nSAA==\nx-argus=ANJJaw==\nx-helios=AAAAgOldh6XkgPCcSOD+1hk6geYVwA9oX+NbtYeS3DNddvJe\nx-medusa=BdJJay2ZBqFJp0QoP2fnRyK/hT1CQgABKUpiQmJOgA8GmNfxwjxH5F+JCetkkJu9CGt/Bvr4nu/iqsaU2ZJ3c9WcOKP1piJSfDNC0OXfPRoB356LGB5MO0DrL/IJkrFIFIWCIb7E0x9mbQYLgP6/vh9xGJ9JPkSm8k3bf/xynb6MJmUO2giwU92qpyrW8hRVdAD1E4lX+Z7gqQgaXZYDcdKs4Hv8G3z79hke9MgZmskI2zVea98rlHs9n0bWi+v/7/3/9f/5/0JC\nx-ss-req-ticket=1800000000036\nx-ss-stub=A6EEAF80FDAD6B40946CB8756B4B08E5"
            },
            {
                    "selector12_mode",
                    "SELECTOR_12",
                    1800000000000L,
                    "https://api5-normal-sinfonlineb.fqnovel.com/novel/player/multi_video_model/v1/",
                    "aid=8662&device_id=1234567890123456&version_code=73932",
                    "eyJiaXpfcGFyYW0iOnsidmlkZW9fcGxhdGZvcm0iOjEwMjR9fQ==",
                    12,
                    "https://api5-normal-sinfonlineb.fqnovel.com/novel/player/multi_video_model/v1/?aid=8662&device_id=1234567890123456&version_code=73932&ts=1800000000&_rticket=1800000000024",
                    "x-gorgon=840400804001f6f8b2480618ea0efc37255dfeb883b5f3fe297d\nx-khronos=1800000000\nx-ladon=a0nSAA==\nx-argus=ANJJaw==\nx-helios=AAAAgOldh6XkgPCcSOD+1hk6geYVwA9oX+NbtYeS3DNddvJe\nx-medusa=BdJJay2ZBqFJp0QoP2fnRyK/hT1CQgABdApiSlJGgZ4KGO2rqkzdIO7YdEl0ywGEXhw3ErInCAzoA8av4J/5DDFQBtfA0hS5rAYaPYIKfTlo+TfsKhFqD/IAn/8BSI9JiDavchdIMLq/CEXzcMkmix7q5rYu5BnwO7fl7UZN/lw7PQHASOLVUq5wYoYunQ/nZPfcOZcvHEq+pV0yEJ2JZbYN6ZMmaGGj9lk+/NgdmskI2xVWa9srlnt9n0bGi0H/7/3/9e/5/0JD\nx-ss-req-ticket=1800000000024\nx-ss-stub=A6EEAF80FDAD6B40946CB8756B4B08E5"
            },
            {
                    "empty_body",
                    "THL_HT",
                    1800000000000L,
                    "https://api5-normal-sinfonlineb.fqnovel.com/novel/player/multi_video_model/v1/",
                    "aid=8662&device_id=1234567890123456&version_code=73932",
                    "",
                    12,
                    "https://api5-normal-sinfonlineb.fqnovel.com/novel/player/multi_video_model/v1/?aid=8662&device_id=1234567890123456&version_code=73932&ts=1800000000&_rticket=1800000000001",
                    "x-gorgon=840400804001eed8d9442d203ca7fc37255dfeb883b5f3fe2965\nx-khronos=1800000000\nx-ladon=a0nSAA==\nx-argus=ANJJaw==\nx-helios=AAAAgOldh6XkgPCcSOD+1hk6geYVwA9oX+NbtYeS3DNddvJe\nx-medusa=BdJJay2ZBqFJp0QoP2fnRyK/hT1CQgABpEoCWlJCgEQJGGpc7FdWSYHW9clxlwVePWtt12bNOjNiKkXQinVo6ihy+UbrgQV0IS9G7fDc+TOF0ECx2+53wKIbK2vJDtXf59FSo9pRG+ZxigR6XSnc/H863fd9t3SqU3aCUZTPqG7g0xtnCyUocE1ZizBiped3AUXGuU71xC9f0zXJY/W/KAIfLaaU/EjH9hke9NgdmssImxVee9urlnp9v0bWi1L/7r3f/e/9f0BC\nx-ss-req-ticket=1800000000001\nx-ss-stub=D41D8CD98F00B204E9800998ECF8427E"
            },
            {
                    "null_body",
                    "THL_HT",
                    1800000000000L,
                    "https://api5-normal-sinfonlineb.fqnovel.com/novel/player/multi_video_model/v1/",
                    "aid=8662&device_id=1234567890123456&version_code=73932",
                    null,
                    6,
                    "https://api5-normal-sinfonlineb.fqnovel.com/novel/player/multi_video_model/v1/?aid=8662&device_id=1234567890123456&version_code=73932&ts=1800000000&_rticket=1800000000000",
                    "x-gorgon=8404008040013e633cef279ab41efc37255dfeb883b5f3fe296e\nx-khronos=1800000000\nx-ladon=a0nSAA==\nx-argus=ANJJaw==\nx-helios=AAAAgOldh6XkgPCcSOD+1hk6geYVwA9oX+NbtYeS3DNddvJe\nx-medusa=BdJJay2ZBqFJp0QoP2fnRyK/hT1CQgABFApCUmJGgZsF2GQiJbeYm3VfhwCJFkH5RoWHZbntpDlJ4yWCiBq9rVrmCg+ivMUX2Y0StJahPMbVM7c+HPuvPxZbWfGvrhoFaQdHjBjalRkIUh8i8JDMh0R6uoxT/cyh4o73mr/TIy4fLIcmxWi8k886H7/iKPavd9eLvHcR5ogOP4PBTkGGHJlsHg0Y3FTF9lk+/MgdGssI2xVWe9+rlHs9n0bGj1/97r3/9f/9f0BC\nx-ss-req-ticket=1800000000000"
            },
            {
                    "special_query",
                    "THL_HT",
                    1800000000000L,
                    "https://api5-normal-sinfonlineb.fqnovel.com/novel/player/multi_video_model/v1/",
                    "aid=8662&device_id=1234567890123456&q=hello%20world%2F%E4%B8%AD%21%27%28~%29&resolution=1280*2772&plus=a%2Bb%26c%3Dd",
                    "eyJiaXpfcGFyYW0iOnsidmlkZW9fcGxhdGZvcm0iOjEwMjR9fQ==",
                    6,
                    "https://api5-normal-sinfonlineb.fqnovel.com/novel/player/multi_video_model/v1/?aid=8662&device_id=1234567890123456&q=hello%20world%2F%E4%B8%AD%21%27%28~%29&resolution=1280*2772&plus=a%2Bb%26c%3Dd&ts=1800000000&_rticket=1800000000000",
                    "x-gorgon=840400804001df718cba0618ea0efc37255dfeb883b5f3fe29e9\nx-khronos=1800000000\nx-ladon=a0nSAA==\nx-argus=ANJJaw==\nx-helios=AAAAgOldh6XkgPCcSOD+1hk6geYVwA9oX+NbtYeS3DNddvJe\nx-medusa=BdJJay2ZBqFJp0QoP2fnRyK/hT1CQgABSEoCQmJCgHsLGKnHG+2Ba6ovtWGkHF4ZcgLNegvLNlvPsW38w9o+/9sK4iwznARlCf3sc64sqfNhre4uhS83h/pI4bU1L3mfY7mK3WFK2ulank/8Fv2dokwBSS1/9eDMFeoJsLDB7EBFqmszWedMme99534EWFYz3toCR9JMLfet732hGlTZtV6754VXE0+h9lke9NgdmskI2zVWe9+rlHt9n07Gi2f/773f/e/5/0JD\nx-ss-req-ticket=1800000000000\nx-ss-stub=A6EEAF80FDAD6B40946CB8756B4B08E5"
            },
            {
                    "cipher_epoch_1",
                    "THL_HT",
                    1800000001123L,
                    "https://api5-normal-sinfonlineb.fqnovel.com/novel/player/multi_video_model/v1/",
                    "aid=8662&device_id=1234567890123456&version_code=73932",
                    "eyJiaXpfcGFyYW0iOnsidmlkZW9fcGxhdGZvcm0iOjEwMjR9fQ==",
                    12,
                    "https://api5-normal-sinfonlineb.fqnovel.com/novel/player/multi_video_model/v1/?aid=8662&device_id=1234567890123456&version_code=73932&ts=1800000001&_rticket=1800000001123",
                    "x-gorgon=840400804001661da2810618ea0efc37255dfeb883b5f3fea97c\nx-khronos=1800000001\nx-ladon=a0nSAQ==\nx-argus=AdJJaw==\nx-helios=AAAAgP8cAFskZQCdtTN/xhkUFMsVwA9oX+NbtYeS3DNddvJe\nx-medusa=BNJJayyZBqFIp0QoPmfnRyO/hT1CQgABkMoCUlJOgRMHWN+JAldMnRIigj3FSj7+/ZWb3Bi8T62AR4sZkk5oPxvqzq5THOHYWQ6iawiQc99qE2H4oEm/5fO2cVyapDFcp1au2yXiS/mocYM6vO5DSSRz05Y8ECivp5gLb7zgOQndXUMzMby+agYNcyIqkUlagd4vk+xALYWA8l0yD/lCK7raSsmxi/jWNVKn6/9bzy+T40IUXjBJXA4UgEbGjxL/7v3f/e/9f0JD\nx-ss-req-ticket=1800000001123\nx-ss-stub=A6EEAF80FDAD6B40946CB8756B4B08E5"
            },
            {
                    "cipher_epoch_2",
                    "THL_HT",
                    1800000002123L,
                    "https://api5-normal-sinfonlineb.fqnovel.com/novel/player/multi_video_model/v1/",
                    "aid=8662&device_id=1234567890123456&version_code=73932",
                    "eyJiaXpfcGFyYW0iOnsidmlkZW9fcGxhdGZvcm0iOjEwMjR9fQ==",
                    5,
                    "https://api5-normal-sinfonlineb.fqnovel.com/novel/player/multi_video_model/v1/?aid=8662&device_id=1234567890123456&version_code=73932&ts=1800000002&_rticket=1800000002124",
                    "x-gorgon=84040080400135e124290618ea0efc37255dfeb883b5f3fe69ba\nx-khronos=1800000002\nx-ladon=a0nSAg==\nx-argus=AtJJaw==\nx-helios=AAAAgIYHv4VhpWqHAYV6IUj2ICoVwA9oX+NbtYeS3DNddvJe\nx-medusa=B9JJay+ZBqFLp0QoPWfnRyC/hT1CQgABIUoCQnJOAaAMmEx6K3M1sgJN6LAvhi82ydzjdgUy1906SGsFgkpJMlFlDHgHhDDuGfrEPBz1pMTe992rhjLvQi43wUDKLxyw5rJ2aNDADeHW+ss9PNE6c+xdaPnaiM4m0d5hP3Rytf9vPuXjFSnWk7DXMqtHeS50GJ0pgVQVl6npe3WIgCuXkr5J0n65Ti1QVb/J5EX9EHE2yq5SgPQJmPltvUbGj6D/7v3/9f/9/0JC\nx-ss-req-ticket=1800000002124\nx-ss-stub=A6EEAF80FDAD6B40946CB8756B4B08E5"
            },
            {
                    "cipher_epoch_3",
                    "THL_HT",
                    1800000003123L,
                    "https://api5-normal-sinfonlineb.fqnovel.com/novel/player/multi_video_model/v1/",
                    "aid=8662&device_id=1234567890123456&version_code=73932",
                    "eyJiaXpfcGFyYW0iOnsidmlkZW9fcGxhdGZvcm0iOjEwMjR9fQ==",
                    11,
                    "https://api5-normal-sinfonlineb.fqnovel.com/novel/player/multi_video_model/v1/?aid=8662&device_id=1234567890123456&version_code=73932&ts=1800000003&_rticket=1800000003123",
                    "x-gorgon=840400804001548034ef0618ea0efc37255dfeb883b5f3fee934\nx-khronos=1800000003\nx-ladon=a0nSAw==\nx-argus=A9JJaw==\nx-helios=AAAAgJGyhLcwZ5NBbt3DXJ9OLy8VwA9oX+NbtYeS3DNddvJe\nx-medusa=BtJJay6ZBqFKp0QoPGfnRyG/hT1CQgABcQoCQlJCgLkBGO74vDVUfZDEU6bIsueklCycXJ3hwBw/7VzYfcsptCk60URD9obDHENHo3W7D1sakvk/VrD6XEvCLPlsPTO164XTarNZNJXSTkAccgZuBDpOJ1x2gHLP+9xc0BZQ1gChCzj3mrlN9JN9QYI9iWieDwRrJB/Zlwi4+OQZYfWYMIxo6Udt7Vq8Qx/CFLsi4BnVw4Hq+tN6YL3Fnk7Wi4n/7r3f/f/5/0JD\nx-ss-req-ticket=1800000003123\nx-ss-stub=A6EEAF80FDAD6B40946CB8756B4B08E5"
            },
    };

    private static final String RNG_BASE = "https://api5-normal-sinfonlineb.fqnovel.com/novel/player/multi_video_model/v1/";
    private static final String RNG_QUERY = "aid=8662&device_id=1234567890123456&version_code=73932";
    private static final String RNG_BODY = "eyJiaXpfcGFyYW0iOnsidmlkZW9fcGxhdGZvcm0iOjEwMjR9fQ==";
    private static final long RNG_NOW = 1800000000000L;
    private static final String RNG_URL = "https://api5-normal-sinfonlineb.fqnovel.com/novel/player/multi_video_model/v1/?aid=8662&device_id=1234567890123456&version_code=73932&ts=1800000000&_rticket=1800000000000";
    private static final String[][] RNG_HEADERS = {
            {"x-gorgon", "84049a1f40018b60e135338a698154e5658ffdb2786967518aac"},
            {"x-khronos", "1800000000"},
            {"x-ladon", "a0nSAA=="},
            {"x-argus", "ANJJaw=="},
            {"x-helios", "4OnW/P5TadoqJMx2YTniob8hADfb5+vxy0Ygx9sCXmTcVETC"},
            {"x-medusa", "BdJJay2ZBqFJp0QoP2fnRyK/hT0BAgABHMpAGBAEAKcF2Ivtw7dhLgtGxHlj6I3Qec5l4S4qeMvrDqqATZKgdvSPGw5dWFYyTCs4eFCGqCrxM1dbRYY41DkoCLfsvFp/oEC98Ets5hLXYG8kYk458v/vtAN7yfKFB6i0wIRo4JDEEaRpyLsSyiEJaJyunzlSldPrAXzKfWiMj/JeGnF4wBdG+9DhbgcgnvLBAHyUt8NZnLiIqjNwhC1AHUxxeCH/5/jf9+f8fwMF"},
            {"x-ss-req-ticket", "1800000000000"},
            {"x-ss-stub", "A6EEAF80FDAD6B40946CB8756B4B08E5"},
    };
    private static final byte[][] RNG_BYTES = {
            {(byte) 255, (byte) 255, (byte) 255, (byte) 255},
            {1, 2, 3, (byte) 132},
            {0, 0, 0, (byte) 128},
    };
    private static final double[] RNG_DOUBLES = {0.123456789, 0.987654321};

    private static final class FixedRandom implements PortableV5Signer.RandomSource {
        @Override public void nextBytes(byte[] target) { Arrays.fill(target, (byte) 0x42); }
        @Override public double nextDouble() { return 0.5d; }
    }

    private static final class SequenceRandom implements PortableV5Signer.RandomSource {
        private final byte[][] byteDraws;
        private final double[] doubleDraws;
        private int byteIndex;
        private int doubleIndex;
        SequenceRandom(byte[][] byteDraws, double[] doubleDraws) {
            this.byteDraws = byteDraws;
            this.doubleDraws = doubleDraws;
        }
        @Override public void nextBytes(byte[] target) {
            System.arraycopy(byteDraws[byteIndex++], 0, target, 0, target.length);
        }
        @Override public double nextDouble() { return doubleDraws[doubleIndex++]; }
    }

    private static LinkedHashMap<String, String> map(String[][] pairs) {
        LinkedHashMap<String, String> out = new LinkedHashMap<>();
        for (String[] pair : pairs) out.put(pair[0], pair[1]);
        return out;
    }

    private static String headersText(Map<String, String> headers) {
        StringBuilder out = new StringBuilder();
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            if (out.length() > 0) out.append('\n');
            out.append(entry.getKey()).append('=').append(entry.getValue());
        }
        return out.toString();
    }

    private static void assertHeaders(String[][] expectedPairs, Map<String, String> actual) {
        LinkedHashMap<String, String> expected = map(expectedPairs);
        assertEquals(expected, actual);
    }

    @Test public void expectedJsonVectorMatchesByteForByte() {
        PortableV5Signer.Result result = new PortableV5Signer(new FixedRandom())
                .sign(BASE, map(EXPECTED_QUERY), EXPECTED_BODY.getBytes(StandardCharsets.UTF_8), NOW, DEVICE_ID);
        assertEquals(EXPECTED_URL, result.url);
        assertEquals(1800000000L, result.epochSeconds);
        assertEquals(1800000000003L, result.requestTicketMillis);
        assertEquals(3, result.selector);
        assertEquals(0, result.branch);
        assertEquals(268, result.headers.get("x-medusa").length());
        assertEquals(48, result.headers.get("x-helios").length());
        assertEquals(52, result.headers.get("x-gorgon").length());
        assertEquals(32, result.headers.get("x-ss-stub").length());
        assertHeaders(EXPECTED_HEADERS, result.headers);
    }

    @Test public void allSelectorBodyAndEpochVectorsMatchReference() {
        for (Object[] vector : FIXED_VECTORS) {
            String name = (String) vector[0];
            PortableV5Signer.TuningMode mode = PortableV5Signer.TuningMode.valueOf((String) vector[1]);
            long now = ((Long) vector[2]).longValue();
            String base = (String) vector[3];
            String rawQuery = (String) vector[4];
            byte[] body = vector[5] == null ? null : Base64.getDecoder().decode((String) vector[5]);
            int selector = ((Integer) vector[6]).intValue();
            String expectedUrl = (String) vector[7];
            String[] expectedHeaderLines = ((String) vector[8]).split("\n");
            LinkedHashMap<String, String> expectedHeaders = new LinkedHashMap<>();
            for (String line : expectedHeaderLines) {
                int delimiter = line.indexOf('=');
                expectedHeaders.put(line.substring(0, delimiter), line.substring(delimiter + 1));
            }
            PortableV5Signer.Result result = new PortableV5Signer(new FixedRandom())
                    .signUrl(base + "?" + rawQuery, body, now, DEVICE_ID, mode);
            assertEquals(name + " url", expectedUrl, result.url);
            assertEquals(name + " selector", selector, result.selector);
            assertEquals(name + " branch", selector % 3, result.branch);
            String ticket = expectedUrl.substring(expectedUrl.indexOf("&_rticket=") + "&_rticket=".length());
            assertEquals(name + " ticket", Long.parseLong(ticket), result.requestTicketMillis);
            assertEquals(name + " x-ss-req-ticket", ticket, result.headers.get("x-ss-req-ticket"));
            assertEquals(name + " headers", expectedHeaders, result.headers);
        }
    }

    @Test public void nonHalfRandomSourceBoundariesMatchReference() {
        PortableV5Signer.Result result = new PortableV5Signer(
                new SequenceRandom(RNG_BYTES, RNG_DOUBLES))
                .signUrl(RNG_BASE + "?" + RNG_QUERY, Base64.getDecoder().decode(RNG_BODY), RNG_NOW, DEVICE_ID);
        assertEquals(RNG_URL, result.url);
        assertEquals(0, result.selector);
        assertHeaders(RNG_HEADERS, result.headers);
    }
}
