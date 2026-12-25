// From 0 at the lower edge of the haze to 1 at the top of the screen.
layout (location = 0) in vec2 v_colorTexCoords;

layout (location = 0) out vec4 v_FragColor;

layout (binding = 0) uniform UBO
{
  vec4 u_color;
};

void main()
{
  float t = v_colorTexCoords.y;
  v_FragColor = vec4(u_color.rgb, u_color.a * t * t * (3.0 - 2.0 * t));
}
