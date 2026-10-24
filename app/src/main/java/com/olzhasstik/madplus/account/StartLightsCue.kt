package com.olzhasstik.madplus.account

enum class StartLightsCue(val lightCount: Int, val fileName: String?) {
    ONE_LIGHT(1, "one_light.png"),
    TWO_LIGHTS(2, "two_lights.png"),
    THREE_LIGHTS(3, "three_lights.png"),
    FOUR_LIGHTS(4, "four_lights.png"),
    FIVE_LIGHTS(5, "five_lights.png"),
    GO(0, null),
}
