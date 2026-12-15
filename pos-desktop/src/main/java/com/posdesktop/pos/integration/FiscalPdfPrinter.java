package com.posdesktop.pos.integration;
import java.awt.print.*;
import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.util.*;
import javax.imageio.ImageIO;
import javax.print.*;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.printing.*;
import org.apache.pdfbox.rendering.PDFRenderer;

/** Imprime el PDF propio respetando sus dimensiones fisicas, sin escalar ni abrir visor. */
public final class FiscalPdfPrinter {
 public String print(Path file,String number)throws Exception{
  var printer=DataicoPdfPrinter.selectPrinter(PrintServiceLookup.lookupPrintServices(null,null),PrintServiceLookup.lookupDefaultPrintService());
  try(var pdf=Loader.loadPDF(file.toFile())){if(!pdf.getCurrentAccessPermission().canPrint()||pdf.getNumberOfPages()==0)throw new PrinterException("El PDF no permite impresion.");var job=PrinterJob.getPrinterJob();job.setPrintService(printer);job.setJobName("POSDesktop "+number);job.setCopies(1);job.setPageable(pages(pdf,job::validatePage));job.print();return printer.getName();}
 }
 static Book pages(PDDocument document,java.util.function.UnaryOperator<PageFormat> validate){var pages=new Book();var printable=new PDFPrintable(document,Scaling.ACTUAL_SIZE,false,0,false);for(var page:document.getPages()){var box=page.getCropBox();Paper paper=new Paper();paper.setSize(box.getWidth(),box.getHeight());paper.setImageableArea(0,0,paper.getWidth(),paper.getHeight());var format=new PageFormat();format.setPaper(paper);double expectedWidth=format.getWidth(),expectedHeight=format.getHeight();var actual=validate.apply((PageFormat)format.clone());if(Math.abs(actual.getWidth()-expectedWidth)>5||actual.getHeight()+5<expectedHeight)throw new IllegalArgumentException("El controlador cambio el ancho o largo del papel. Revisa el formato A4, 80 mm o 58 mm y la longitud admitida.");pages.append(printable,actual);}return pages;}
 public static List<byte[]> renderPreviewPngs(byte[] pdfBytes)throws Exception{
  try(var pdf=Loader.loadPDF(pdfBytes)){
   var renderer=new PDFRenderer(pdf);
   List<byte[]> pages=new ArrayList<>(pdf.getNumberOfPages());
   for(int i=0;i<pdf.getNumberOfPages();i++){
    var out=new ByteArrayOutputStream();
    ImageIO.write(renderer.renderImageWithDPI(i,144f),"png",out);
    pages.add(out.toByteArray());
   }
   return pages;
  }
 }
}
