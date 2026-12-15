package com.tchello.edisciplinas.ui

import java.io.File
import java.io.RandomAccessFile
import org.junit.Assert.*
import org.junit.Test

class PaperDestinationsTest {
    private fun read(dest:String,broken:Boolean=false):List<PaperLink> {
        val pdf=StringBuilder("%PDF-1.4\n")
        val offsets=mutableListOf<Int>()
        fun obj(content:String){offsets+=pdf.length;pdf.append("${offsets.size} 0 obj\n<< $content >>\nendobj\n")}
        obj("/Type/Catalog /Pages 2 0 R");obj("/Type/Pages /Count 2 /Kids [3 0 R 4 0 R]")
        obj("/Type/Page /Parent 2 0 R /MediaBox[0 0 600 800] /Annots [5 0 R]")
        obj("/Type/Page /Parent 2 0 R /MediaBox[0 0 600 800]")
        obj("/Subtype/Link /Rect [60 640 180 720] $dest")
        val at=pdf.length;pdf.append("xref\n0 6\n0000000000 65535 f \n")
        offsets.forEach {pdf.append("${it.toString().padStart(10,'0')} 00000 n \n")}
        pdf.append("trailer\n<< /Root 1 0 R /Size 6 >>\nstartxref\n${if(broken)2 else at}\n%%EOF\n")
        val tmp=File.createTempFile("doc", ".pdf")
        try {tmp.writeText(pdf.toString());return RandomAccessFile(tmp,"r").use {PaperDestinations(it,2).links(0)}} finally {tmp.delete()}
    }
    @Test fun mapsFitInPageOrderAndFlipsOrigin(){
        val a=read("/Dest [4 0 R /Fit]").single();assertEquals(1,a.page);assertNull(a.url)
        assertTrue(a.box.contains(PaperPoint(0,.2f,.15f)));assertFalse(a.box.contains(PaperPoint(0,.2f,.85f)))
    }
    @Test fun malformedAndNonLocalActionsAreIgnored(){
        assertTrue(read("/Dest [4 0 R /Fit]",true).isEmpty());assertTrue(read("/Dest [72 0 R /Fit]").isEmpty())
        assertTrue(read("/A << /S /GoToR /D [4 0 R /Fit] >>").isEmpty())
    }
}
