package local.powerwatch;

import java.util.ArrayList;
import java.util.List;

/** How the digits of Sumyoblenergo's pictures look: the width and then the rows, bit x being pixel x. From ukraine-energy-monitor (MIT, see THIRD_PARTY.md). */
final class SumyFont {
    static final class Sample {
        final char c; final long[] rows;
        Sample(char c, long[] rows) { this.c = c; this.rows = rows; }
    }

    static List<Sample> samples(String font) {
        List<Sample> l = new ArrayList<>();
        for (String s : ALL) {
            if (!s.startsWith(font + " ")) continue;
            String[] n = s.substring(font.length() + 3).split(",");
            long[] rows = new long[n.length];
            for (int i = 0; i < n.length; i++) rows[i] = Long.parseLong(n[i], 36);
            l.add(new Sample(s.charAt(font.length() + 1), rows));
        }
        return l;
    }

    private static final String[] ALL = {
        "time 0 f,1kg,35k,6bg,cam,bvi,npq,npr,npr,npr,m4v,m4v,m4v,m4v,npr,npr,npr,npr,b2m,bvi,cjg,6bg,35c,dc",
        "time 0 f,1k0,35k,6bg,cak,b32,nq6,npq,m4v,m4v,m4v,m4v,m4v,m4v,m4v,m4v,npq,npq,nq6,bvi,cn0,6bc,35c,qo",
        "time 0 f,s0,35k,6bg,5z2,bvi,b2n,npr,npr,npj,npj,npj,npj,npj,npj,npj,npr,b2n,bv2,bvi,67y,35o,1ko,dc",
        "time 1 9,dc,ds,e0,e6,e7,dr,di,dc,dc,dc,dc,dc,dc,dc,dc,dc,dc,dc,dc,dc,dc,dc,0",
        "time 1 9,cg,ds,e0,e4,e7,dr,cm,cg,cg,cg,cg,cg,cg,cg,cg,cg,cg,cg,cg,cg,cg,cg,0",
        "time 2 f,s8,35q,6bj,5xr,buq,buo,buo,buo,buo,5xc,5xc,2yo,1hc,qo,dc,6o,3c,1o,u,pa7,pa7,pa7,0",
        "time 2 f,1kg,35o,6bj,c9a,buu,b28,b28,buo,buo,5j4,5xc,2yo,1hc,qo,rk,ds,6w,3g,u,pa7,pa7,pa7,0",
        "time 3 f,1ko,6bi,6bj,c9b,buq,b28,b28,buo,c8w,6bc,35k,6bc,cm8,ohs,npc,npc,npc,npc,oht,cgv,6bj,35r,e0",
        "time 4 h,buo,c8w,c8w,cg0,cjk,cjk,clc,c80,c1c,c1c,by0,bwc,bvg,bvi,2t4v,2t4v,2t4v,2t4v,buo,buo,buo,buo,0",
        "time 4 h,buo,c8w,cg0,cg0,cjk,clc,clc,c80,c1c,bxs,by0,bwc,bvi,bvi,2t4v,2t4v,2t4v,2t4v,buo,buo,buo,buo,0",
        "time 5 f,6bg,6bg,6bg,1q,u,u,u,u,e6,35q,6bi,cn0,buo,npc,npc,npc,npc,npc,bur,clb,6bj,35q,e4",
        "time 5 f,6bi,6bi,6bi,1q,u,e,e,e,e6,35q,6bi,cn2,buo,npc,npc,npc,npc,b28,bur,ckf,6bj,1kv,e4",
        "time 6 f,clc,cm8,cmw,3g,1o,u,u,e,1ji,6bj,cn3,ccf,nq7,npr,m4v,m4v,m4u,npq,nq6,ccc,6bg,35k,rk",
        "time 6 f,69s,6b4,6bc,3g,1o,u,e,f,1jj,6bj,cn3,ccf,nq7,npr,npr,npr,npr,npq,bvi,cjg,6bg,35k,rk",
        "time 7 f,pa7,pa7,pa7,ohs,b28,buo,buo,5xc,5xc,2yo,2yo,1hc,1hc,qo,qo,cg,dc,dc,6o,6o,3c,3c,0",
        "time 8 f,1kg,6bg,cn2,bvi,b2m,b2m,b2m,bvi,cak,6bg,1ko,35k,6bg,bvi,npr,npr,m4v,npr,npr,cam,cn2,6bg,1k0",
        "time 8 f,1kg,6bg,6bi,bvi,bv3,b2n,bv2,bvi,5z2,35o,1ko,35o,6bi,c9q,npr,npj,npj,npj,npr,can,cn2,35o,s0",
        "time 9 f,1kg,35o,6bi,c9q,bv3,npr,npr,npr,npr,npr,oin,pa6,pa4,pa0,npc,b28,buo,buo,5xc,69w,35o,sc,70",
        "time : 4,0,0,0,0,0,6,f,f,f,f,0,0,0,0,0,0,0,0,f,f,f,f,7",
        "time - 8,0,0,0,0,0,0,0,0,0,0,0,0,73,73,73,73,0,0,0,0,0,0,0",
        "length 0 d,e0,sc,1e6,16u,2dj,2df,2df,2df,2df,5j7,2df,2df,2df,2df,2dj,16u,1e6,sc,ds,0,0,0,0,0",
        "length 0 d,ds,1ks,17g,2dq,2di,5jb,5jb,4qv,4qr,4qr,4qr,4qv,5jb,5ja,2di,2dq,17g,1ko,ds,0,0,0,0,0",
        "length 1 7,34,3c,3i,2v,2r,2o,2o,2o,2o,2o,2o,2o,2o,2o,2o,2o,2o,2o,2o,0,0,0,0,0",
        "length 2 c,e0,se,1dz,16o,2rk,2rk,16o,16o,lc,ow,cg,68,34,1k,s,e,7,35r,35r,0,0,0,0,0",
        "length 3 d,e0,1ku,2rr,2dc,2dc,2dc,2rk,1ds,e0,s8,2rk,2dc,5j4,5j4,5j4,2dc,2rn,1kv,e6,0,0,0,0,0",
        "length 3 d,s8,1ku,2ry,5j4,5j4,5j4,2dc,1ds,s8,1kg,2rk,5j4,4qo,4qo,4qo,5j4,2rn,1kv,e4,0,0,0,0,0",
        "length 4 e,16o,1ds,1hc,1hc,1c0,19c,19s,180,17c,17g,170,16u,16r,cn3,cn3,16o,16o,16o,16o,0,0,0,0,0",
        "length г 9,0,0,0,0,0,e7,e7,3,3,3,3,3,3,3,3,3,3,3,3,0,0,0,0,0",
        "length о d,0,0,0,0,0,s0,1ks,2ry,5ja,4qv,4qr,4qr,4qr,4qr,4qv,5ja,2ry,1ks,s0,0,0,0,0,0",
        "length д f,0,0,0,0,0,6ao,6ao,5ls,5ls,5ls,5ls,5kg,5kg,5kg,5js,5js,5jg,pa7,pa7,m4n,m4n,m4n,m4n,m4n",
        "length х c,0,0,0,0,0,2rr,16u,1e4,po,c8,6o,6o,6o,ds,bc,m4,1e6,2rq,2df,0,0,0,0,0",
        "length в c,0,0,0,0,0,e7,1kv,16r,16r,16r,1dv,e7,sf,16r,2df,2df,2rn,1kv,e7,0,0,0,0,0",
        "length . 4,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,4,e,f,6,0,0,0,0,0",
        "header 0 p,1edc,5m80,b8io,mh2o,189a0,2f3ek,2ca64,4u6gu,4ok72,4ok66,9ocv2,9ocv3,9d4bj,9d4bj,9d4bj,9d4b3,jcpov,jcpov,jcpov,jcpov,jcpov,jcpov,jcpov,9d4b3,9d4bj,9d4bj,9d4bj,9ocv3,9ocv2,9ocv2,4ok72,4u6gs,4u6ik,2f3eg,189a0,18y5s,mh28,5m80,1edc",
        "header 0 p,1edc,5m80,mh28,18y5s,17jzs,2f3eg,4u6ik,4u6gs,4ok72,9ocvy,9ocv2,9d4bi,9d4bj,9d4bj,jcppb,jcppb,jcppb,jcpov,jcpov,jcpov,jcpov,jcpov,jcppb,jcppb,jcppb,9d4bj,9d4bj,9d4bi,9ocv2,9ocvy,4ok72,4u6gs,4u6ik,2f3eg,2gi60,18y5s,mh28,b8hs,1edc",
        "header 0 o,1edc,5m80,b8j4,mh2w,189a0,17jp8,2f398,2ca4e,4u6fy,4ok66,4ok67,9ocv3,9ocun,9ocun,9d4b3,9d4b3,9d4b3,9d4b3,9d4b3,9d4b3,9d4b3,9d4b3,9d4b3,9d4b3,9d4b3,9ocun,9ocun,9ocv3,4ok67,4ok66,4u6fy,4u6gu,2f398,2ghvg,189a0,mh2o,b8io,5m80,1edc",
        "header 1 e,0,c8w,cg0,cjk,cm8,cmo,c1o,by6,can,c9q,c90,c8w,c8w,c8w,c8w,c8w,c8w,c8w,c8w,c8w,c8w,c8w,c8w,c8w,c8w,c8w,c8w,c8w,c8w,c8w,c8w,c8w,c8w,c8w,c8w,c8w,c8w,c8w,0",
        "header 1 e,0,c8w,cg0,clc,cm8,cmo,cfw,cce,can,c9a,c90,c8w,c8w,c8w,c8w,c8w,c8w,c8w,c8w,c8w,c8w,c8w,c8w,c8w,c8w,c8w,c8w,c8w,c8w,c8w,c8w,c8w,c8w,c8w,c8w,c8w,c8w,c8w,0",
        "header 1 d,0,5xc,680,69s,6ao,6bc,64c,60u,5y7,5xq,5xi,5xc,5xc,5xc,5xc,5xc,5xc,5xc,5xc,5xc,5xc,5xc,5xc,5xc,5xc,5xc,5xc,5xc,5xc,5xc,5xc,5xc,5xc,5xc,5xc,5xc,5xc,5xc,0",
        "header 2 o,1egw,5m9c,mh2w,18y66,188zj,2ghsu,2f37w,4u6f4,4u6f4,4u6f4,4u6f4,4u6f4,4u6f4,2ca2o,2f37k,2f37k,17jls,17jls,lrsw,avwg,b280,5j40,2rk0,1ds0,ow0,cg0,680,340,1k0,s0,e0,70,3i,1r,9zldr,9zldr,9zldr,9zldr,0",
        "header 2 p,2sxs,b8io,mh2w,18y64,2ghz2,2f398,4u6fg,4u6f4,4ok5c,4ok5c,4ok5c,4ok5c,4u6f4,4u6f4,4u6f4,2f37k,2f37k,17jls,lrsw,lrsw,avwg,5fy8,2pz4,1czk,ohs,c8w,64g,328,1j4,rk,ds,6w,3g,1q,jz6rj,jz6rj,jz6rj,jz6rj,0",
        "header 2 p,2sxs,b8io,mh2w,18y64,2ghz2,4wzlo,4u6fc,4u6f4,4ok5c,4ok5c,4ok5c,4ok5c,4ok5c,4u6f4,4u6f4,2ca2o,2f37k,17jls,17jls,lrsw,avwg,5fy8,2pz4,2rk0,1ds0,ow0,cg0,680,340,rk,ds,6w,3g,1q,jz6rj,jz6rj,jz6rj,jz6rj,0",
        "header 3 p,2t1c,b8j4,18y64,2hwce,2ghvi,4wzks,4u6f4,9ocu8,9ocu8,9ocu8,9ocu8,9ocu8,4u6f4,4u6f4,2f37k,2ghs0,18ruo,b8hs,2t34,mh1c,2hwao,4ye4g,4u6f4,9ocu8,9ocu8,jcpog,jcpog,jcpog,jcpog,jcpog,jcpog,9ocu8,9ocu8,4u6f7,4ye5b,2hwcf,18y67,b8ji,1ek0",
        "header 4 s,0,2f37k,2ghs0,2ghs0,2h728,2hjpc,2hjpc,2eww0,2f01s,2dlhc,2cxs0,2cykg,2cmbk,2cg00,2cg74,2cd4w,2cbk0,2catc,2cau8,2cag0,2ca9c,2ca9k,2ca64,2ca4c,2ca4e,2ca3j,4fti4f,4fti4f,4fti4f,4fti4f,2ca2o,2ca2o,2ca2o,2ca2o,2ca2o,2ca2o,2ca2o,2ca2o,0",
        "header 5 o,0,18y60,18y64,18y64,18y64,1o,1o,1o,1o,1o,1o,1o,1o,1o,1q,1q,1eke,b8ji,mh32,18y64,2h728,4wzk0,4u6f4,4u6f4,9ocu8,9ocu8,9ocu8,9ocu8,9ocu8,9ocu8,4ok5c,4u6f4,4u6f4,2f37n,2h72n,18y67,b8jj,5m9q,p9s",
        "header 6 o,18v0g,18xs0,18y2o,18y4g,34w,s0,e0,6w,3g,3g,1q,1q,u,u,v,2srj,mh0f,18y5b,2hwcf,4wzr3,4u6in,9ocvz,9ocv3,9d4bj,9d4bj,9d4b3,9d4b3,9d4bj,9d4bj,9d4bi,9ocvy,9ocvy,4u6ik,4wzr0,2gi60,18y5s,mh28,b8hs,2sqo",
        "header 7 p,0,jz6rj,jz6rj,jz6rj,jz6rj,jcpog,9d4ao,9ocu8,4ok5c,4u6f4,4u6f4,2f37k,2f37k,17jls,17jls,l2io,lrsw,aj9c,avwg,59mo,5fy8,5fy8,2pz4,2pz4,1czk,1czk,ohs,ohs,c8w,c8w,5xc,64g,64g,328,328,1j4,1j4,rk,0",
        "header 8 o,1egw,b8io,mh2o,18y60,2ghz0,2f3b2,4u6gu,4u6fy,4ok66,4ok66,4u6fy,4u6gu,2ca4e,2f3b0,17jss,ls6w,b3sg,5m8w,1egw,5m80,b8j4,18s8o,2h798,4wzlq,4u6gu,9ocv3,9ocun,9d4b3,9d4b3,9d4b3,9d4b3,9ocun,9ocv3,4u6gv,4ye7y,2hwcc,18y60,b8j4,2t1c",
        "header 9 o,p6o,5m8w,b8j4,mh2w,18930,17jpa,2f39a,2ca3j,4u6fz,4ok5r,4ok5r,9ocun,9d4b3,9d4b3,9ocun,9ocun,9ocv3,9tz4v,9wsam,9y6wu,9zldo,9tz3s,9r5yo,9opfk,4ok5c,4ok5c,4ok5c,4u6f4,2ca2o,2f37k,2f37k,17jls,188w0,m4g0,b5ds,5m9o,2t4s,pa4,35o",
        "header . 6,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,u,1r,1r,1r,1r,1r,u",
        "header Г l,0,18y67,18y67,18y67,18y67,f,f,f,f,f,f,f,f,f,f,f,f,f,f,f,f,f,f,f,f,f,f,f,f,f,f,f,f,f,f,f,f,f,0",
        "header П s,0,4fti4f,4fti4f,4fti4f,4fti4f,4atpfz,4atpfz,4atpfz,4atpfz,4atpfz,4atpfz,4atpfz,4atpfz,4atpfz,4atpfz,4atpfz,4atpfz,4atpfz,4atpfz,4atpfz,4atpfz,4atpfz,4atpfz,4atpfz,4atpfz,4atpfz,4atpfz,4atpfz,4atpfz,4atpfz,4atpfz,4atpfz,4atpfz,4atpfz,4atpfz,4atpfz,4atpfz,4atpfz,0",
        "header В o,0,0,0,0,0,0,0,0,0,0,9d4bj,9d4bj,9d4bj,9d4bj,9d4bj,9d4bj,9d4bj,9d4bj,9d4bj,9d4bj,9d4bj,9d4bj,9zldr,9zldr,9zldr,9zldr,9d4bj,9d4bj,9d4bj,9d4bj,9d4bj,9d4bj,9d4bj,9d4bj,9d4bj,9d4bj,9d4bj,9d4bj,0",
        "header н p,0,2t4v,mh33,18y67,2hwcf,4ye4v,9tz4f,9ocun,9ocun,9ocun,9d4b3,9ocun,9ocun,9ocun,4u6fj,4wzkf,2h72n,mh33,5m9r,mh33,2hwcf,4wzkf,9ocun,jny8f,jcpov,jcpov,iq8lr,iq8lr,jcpov,jcpov,jcpov,jny8f,9tz4f,9y6tr,4zsov,2hwcf,mh33,5m9r,0",
        "header а n,0,0,0,0,0,0,0,0,0,0,2sxs,b8io,18y60,18y5s,2ghyo,2f37k,2ca2o,4u6f4,4u6f4,4u6f4,4u6f4,4zsao,4zsn4,4zsog,4u9ks,4u6m4,4u6gu,4u6gu,4u6fz,4u6fz,4u6fz,4wzkv,4ye5b,4ye67,4zg5a,4rda6,4pypo,4p9fc,6ao",
        "label 1 f,ow0,p34,p8g,p9c,p9s,pa0,pa6,pa7,ozi,oxq,ows,ow0,ow0,ow0,ow0,ow0,ow0,ow0,ow0,ow0,ow0,ow0,ow0,ow0,ow0,ow0,ow0,ow0,ow0,ow0,ow0,ow0,ow0,ow0,ow0,ow0,0",
        "label 2 p,buo,5m80,mh2o,18y64,2hwce,2hwce,4z3lo,4wzlo,4wzko,4wzk0,4wzk0,4wzk0,4wzk0,4wzk0,4ye4g,2ghs0,2h728,18lj4,18lj4,mark,b5ds,5kow,5lhc,2sqo,1edc,p6o,clc,6ao,1kg,s8,e4,jz6ri,jz6rj,jz6rj,jz6rj,jz6rj,jz6rj,0",
        "label 3 p,buo,5m80,mh2w,18y64,2hwcf,4zsou,4ye7y,4wzks,9ws8w,9ws8w,9ws8w,9ws8w,4wzk0,4ye4g,2h728,2ht6o,18y5c,mh28,mh28,2hwbk,4zso0,4z3eo,9ws8w,9tz40,jtkhs,jtkhs,jtkhs,jtkhs,jtkhs,9tz40,9ws93,9yw5b,4zsov,2hwcf,18y67,b8ji,2t4o,0",
        "label 4 s,2ghs0,2h728,2h728,2hjpc,2hq0w,2hq0w,2ht6o,2hurk,2hvk0,2hvk0,2fs3k,2fsao,2ffnk,2f9fk,2f9hc,2f6bk,2f4rk,2f3zk,2f3zs,2f3lk,2f3ek,2f3em,4ye7y,4fti4f,4fti4f,4fti4f,4fti4f,4fti4f,2f37k,2f37k,2f37k,2f37k,2f37k,2f37k,2f37k,2f37k,0",
        "label 5 o,0,18y64,18y64,18y64,18y64,18y64,70,3g,3g,3g,3i,3i,3i,3i,pa6,5m9q,mh32,18y66,2hwce,2hvy0,4z3eo,4ye4g,9ws8w,9ws8w,9tz40,9tz40,9tz40,9ws8w,4wzk0,4ye4g,4ye4n,2hjq7,2hwcf,18y67,b8jj,5m9q,1ek8,0",
        "label 6 o,avwg,2hvy8,2hw8w,2hwao,2hwbk,2ghrk,1ko,s8,e4,70,72,3i,3i,1r,5m4f,mh33,18y67,2hwcf,4zsov,4yein,9wsfz,9wscf,9tz5r,9tz5r,9tz5r,9tz5r,9tz5r,9tz5r,9tz7i,9wsce,4yebi,4z470,2hwc8,18y60,18y5s,b8hs,2t1c,0",
        "label . 8,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,o,3i,3j,3j,73,3j,3j,1q,o"
    };
}
