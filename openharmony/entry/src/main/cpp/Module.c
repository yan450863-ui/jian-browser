#include <napi/native_api.h>

bool RemuxToMp4(int input, int output);

// Called only by the ArkTS worker. The caller owns both file descriptors.
static napi_value Remux(napi_env env, napi_callback_info info)
{
    napi_value args[2];
    size_t count = 2;
    int32_t input, output;
    bool ok = napi_get_cb_info(env, info, &count, args, NULL, NULL) == napi_ok && count == 2 &&
        napi_get_value_int32(env, args[0], &input) == napi_ok &&
        napi_get_value_int32(env, args[1], &output) == napi_ok &&
        input >= 0 && output >= 0 && input != output && RemuxToMp4(input, output);
    napi_value result;
    napi_get_boolean(env, ok, &result);
    return result;
}

static napi_value Init(napi_env env, napi_value exports)
{
    napi_property_descriptor method = { "remux", NULL, Remux, NULL, NULL, NULL, napi_default, NULL };
    napi_define_properties(env, exports, 1, &method);
    return exports;
}

NAPI_MODULE_X(jianmp4, Init, NULL, 0)
