package com.tchello.edisciplinas.ui

import java.io.RandomAccessFile

/** Some PDFium builds omit plain /Dest [ref /Fit] annotations. Resolve only local
 * page references in classic single-xref files. No content streams, URL actions,
 * incremental updates or arbitrary recursion. A miss leaves native links intact. */
internal class PaperDestinations(private val source:RandomAccessFile,private val count:Int) {
    private val ref=Regex("(\\d{1,8})\\s+0\\s+R\\b")
    private val destination=Regex("/(?:Dest|D)\\s*\\[\\s*(\\d{1,8})\\s+0\\s+R\\s*/(?:Fit|FitH|FitV|XYZ)\\b")
    private val number=Regex("-?\\d{1,9}(?:\\.\\d{1,8})?")
    private val offsets=HashMap<Int,Long>()
    private val loaded by lazy { runCatching { index() }.getOrNull() }
    private var budget=0
    private fun fragment(at:Long,limit:Int):String {
        require(at in 0 until source.length())
        val size=minOf(source.length()-at,limit.toLong()).toInt();budget-=size;require(budget>=0)
        source.seek(at);return ByteArray(size).also{source.readFully(it)}.toString(Charsets.ISO_8859_1)
    }
    private fun obj(id:Int):String {
        val at=offsets.getValue(id)
        var s=fragment(at,1024)
        if("endobj" !in s)s=fragment(at,32768)
        require(s.startsWith("$id 0 obj") && "endobj" in s)
        s=s.substringBefore("endobj");require("stream" !in s);return s
    }
    private fun index():List<Int> {
        budget=2*1024*1024
        val tail=fragment(maxOf(0L,source.length()-2048),2048)
        val start=tail.substringAfterLast("startxref").trimStart().takeWhile(Char::isDigit).toLong()
        val table=fragment(start,768*1024);require(table.startsWith("xref"))
        val trailer=table.substringAfter("trailer","");require(trailer.isNotEmpty() && listOf("/Encrypt","/Prev","/XRefStm").none{it in trailer})
        val rows=table.substringBefore("trailer").lineSequence().map{it.trim()}.filter{it.isNotEmpty()}.iterator()
        require(rows.next()=="xref");val space=Regex("\\s+")
        while(rows.hasNext()){
            val header=rows.next().split(space);require(header.size==2)
            val first=header[0].toInt();val size=header[1].toInt();require(first>=0 && size in 1..32000 && first<=Int.MAX_VALUE-size)
            repeat(size){n->val row=rows.next().split(space);require(row.size==3);if(row[2]=="n" && row[1]=="00000")offsets[first+n]=row[0].toLong()}
        }
        fun named(s:String,name:String)=ref.find(s.substringAfter("/$name","").trimStart())!!.also{require(it.range.first==0)}.groupValues[1].toInt()
        val catalog=obj(named(trailer,"Root"));val ordered=ArrayList<Int>();val visited=hashSetOf<Int>()
        fun visit(id:Int,depth:Int){
            require(depth<20 && visited.add(id) && visited.size<4096)
            val node=obj(id);val kids=node.substringAfter("/Kids","").trimStart()
            require(kids.startsWith('[') && ']' in kids)
            val ids=ref.findAll(kids.substringBefore(']')).map{it.groupValues[1].toInt()}.toList()
            val total=node.substringAfter("/Count").trimStart().takeWhile(Char::isDigit).toInt()
            require(total in 1..count && ids.isNotEmpty())
            val before=ordered.size
            if(ids.size==total)ordered.addAll(ids) else ids.forEach{visit(it,depth+1)}
            require(ordered.size-before==total && ordered.size<=count)
        }
        visit(named(catalog,"Pages"),0);require(ordered.size==count && ordered.distinct().size==count)
        return ordered
    }
    private fun box(s:String,name:String):List<Float> {
        val after=s.substringAfter("/$name","").trimStart();require(after.startsWith('[') && ']' in after)
        return number.findAll(after.substringBefore(']')).map{it.value.toFloat()}.toList().also{require(it.size==4)}
    }
    fun links(i:Int):List<PaperLink> = try { pageLinks(i) } catch(_:Exception){emptyList()}
    private fun pageLinks(i:Int):List<PaperLink> {
        val pages=loaded?:return emptyList();budget=256*1024
        val page=obj(pages[i]);if("/Annots" !in page || "/Rotate" in page || "/CropBox" in page)return emptyList()
        val media=box(page,"MediaBox");val w=media[2];val h=media[3]
        require(media[0]==0f && media[1]==0f && w>0 && h>0)
        val raw=page.substringAfter("/Annots").trimStart()
        val array=if(raw.startsWith('['))raw else obj(ref.find(raw)!!.groupValues[1].toInt()).substringAfter("obj").trimStart()
        require(array.startsWith('['))
        val result=mutableListOf<PaperLink>();var pos=1
        repeat(128){
            while(pos<array.length && array[pos].isWhitespace())pos++
            if(array.getOrNull(pos)==']')return result
            val annotation=if(array.startsWith("<<",pos)){
                val start=pos;var depth=1;pos+=2
                while(depth>0 && pos+1<array.length){when {
                    array.startsWith("<<",pos)->{depth++;pos+=2}
                    array.startsWith(">>",pos)->{depth--;pos+=2}
                    else->pos++
                }}
                require(depth==0);array.substring(start,pos)
            }else{
                val link=ref.matchAt(array,pos)?:return result;pos=link.range.last+1;obj(link.groupValues[1].toInt())
            }
            if("/Link" !in annotation || "/URI" in annotation || "/GoToR" in annotation || '(' in annotation || "/JS" in annotation)return@repeat
            val match=destination.find(annotation)?:return@repeat
            val target=pages.indexOf(match.groupValues[1].toInt());if(target<0)return@repeat
            val r=box(annotation,"Rect");if(r[0]<0 || r[1]<0 || r[0]>=r[2] || r[1]>=r[3] || r[2]>w || r[3]>h)return@repeat
            result+=PaperLink(PaperBox(r[0]/w,1-r[3]/h,r[2]/w,1-r[1]/h),page=target)
        }
        return result
    }
}
