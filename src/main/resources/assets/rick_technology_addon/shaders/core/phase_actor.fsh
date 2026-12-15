#version 150
uniform sampler2D Sampler0,Sampler1;
uniform vec4 Region,Effect;
uniform vec2 Texel;
in vec2 uv;
out vec4 fragColor;
float hash(float k){return fract(sin(k*1.731+Effect.w)*19473.13);}
void main(){
    vec2 f=(uv-Region.xy)/Region.zw;
    float row=f.y*64., n=floor(row);
    float amount=smoothstep(0.,1.,Effect.x);
    float band=smoothstep(hash(n)*.38,.54+hash(n)*.46,amount);
    float drift=sin(Effect.z*3.+n*2.+Effect.w)*(.26+.74*hash(n+2.));
    float dx=Region.z*.012*drift*band;
    vec2 p=uv+vec2(dx,0);
    if(any(lessThan(p,Region.xy))||any(greaterThan(p,Region.xy+Region.zw)))discard;
    vec4 body=texture(Sampler0,p);
    if(body.a<.003)discard;
    float adjacent=min(texture(Sampler0,p+vec2(Texel.x*1.4,0)).a,texture(Sampler0,p-vec2(Texel.x*1.4,0)).a);
    float edge=clamp((body.a-adjacent)*2.,0.,1.);
    float stripe=1.-smoothstep(.06,.15,abs(fract(row+.10*sin(Effect.z*2.))- .52));
    float wide=.30+.41*hash(n)+.25*stripe;
    vec3 real=clamp(body.rgb/max(body.a,.04),0.,1.);
    float luma=dot(real,vec3(.24,.64,.12));
    vec3 ice=mix(vec3(.10,.44,.66),vec3(.65,.94,.99),clamp(.35*luma+.43*stripe+.48*edge+.12*hash(n),0.,1.));
    // Put band contrast in the blue material. A solid skin texel retains exactly the host's opacity.
    ice*=.72+.28*wide;
    float alpha=body.a*mix(1.,Effect.y,amount);
    if(alpha<.0005)discard;
    fragColor=vec4(mix(real,ice,band),alpha);
    gl_FragDepth=texture(Sampler1,p).r;
}
