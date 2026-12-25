Fixtures of EngineAssetsF3Test (ENGINE-ASSETS-SPEC-ja.md F3), all made here from ffmpeg's own test sources:

tone-lr.ogg      ffmpeg -f lavfi -i sine=frequency=660:duration=0.5:sample_rate=22050 -filter_complex "[0]pan=stereo|c0=0*c0|c1=c0"
                 -c:a vorbis -strict -2   (left silent, right 660 Hz at amplitude 1/8: the channels coupled, the magnitude 0;
                 ffmpeg's own NEON decoder gets this right channel wrong, the specification's coupling gives the sine back)
mandel.png       ffmpeg -f lavfi -i mandelbrot=s=40x30 -frames:v 1
lossless.webp    cwebp -lossless -z 9 mandel.png
lossy.webp       cwebp -q 80 mandel.png;  lossy.rgba = dwebp lossy.webp -pam, its RGBA bytes (the expected pixels)
lossy-alpha.webp cwebp -q 60 of a 48x32 testsrc2 picture whose alpha rises left to right;  lossy-alpha.rgba as above
fr1-3.png, anim.webp   img2webp -lossless -loop 0 -d 150 fr1.png fr2.png fr3.png (each frame's left part transparent)
