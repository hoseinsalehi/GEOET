package it.geoframe.blogspot.geoet.runner;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import ucar.ma2.Array;
import ucar.nc2.Attribute;
import ucar.nc2.Dimension;
import ucar.nc2.NetcdfFile;
import ucar.nc2.NetcdfFileWriter;
import ucar.nc2.NetcdfFiles;
import ucar.nc2.Variable;

/** Splits a completed combined Prospero NetCDF into one self-contained file per output variable. */
final class NetcdfOutputSplitter {
    public static void main(String[] args)throws Exception{
        if(args.length!=1)throw new IllegalArgumentException("Usage: NetcdfOutputSplitter combined.nc");
        for(Product product:split(java.nio.file.Paths.get(args[0])))
            System.out.println(product.variable+" -> "+product.path);
    }
    static final class Product {
        final String variable; final Path path;
        Product(String variable,Path path){this.variable=variable;this.path=path;}
    }

    static List<Product> split(Path combined)throws Exception{
        List<Product> products=new ArrayList<Product>();
        try(NetcdfFile source=NetcdfFiles.open(combined.toString())){
            for(Variable data:source.getVariables()){
                if(data.getRank()!=2)continue;
                Path target=combined.resolveSibling(combined.getFileName().toString()+"."+data.getShortName()+".nc");
                writeOne(source,data,target);products.add(new Product(data.getShortName(),target));
            }
        }
        if(products.isEmpty())throw new IllegalArgumentException("No [time,point] output variables found in "+combined);
        return products;
    }

    private static void writeOne(NetcdfFile source,Variable data,Path target)throws Exception{
        NetcdfFileWriter writer=NetcdfFileWriter.createNew(NetcdfFileWriter.Version.netcdf3,target.toString());
        try{
            writer.setLargeFile(true);
            Dimension sourceTime=data.getDimension(0),sourcePoint=data.getDimension(1);
            Dimension time=writer.addDimension(null,sourceTime.getShortName(),sourceTime.getLength());
            Dimension point=writer.addDimension(null,sourcePoint.getShortName(),sourcePoint.getLength());
            List<Variable> coordinates=new ArrayList<Variable>();
            for(Variable variable:source.getVariables()){
                if(variable.getRank()==1){
                    Dimension targetDimension=variable.getDimension(0).getShortName().equals(sourceTime.getShortName())?time:point;
                    Variable created=writer.addVariable(null,variable.getShortName(),variable.getDataType(),Arrays.asList(targetDimension));
                    copyAttributes(writer,created,variable);coordinates.add(variable);
                }else if(variable.getRank()==0){
                    Variable created=writer.addVariable(null,variable.getShortName(),variable.getDataType(),new ArrayList<Dimension>());
                    copyAttributes(writer,created,variable);coordinates.add(variable);
                }
            }
            Variable output=writer.addVariable(null,data.getShortName(),data.getDataType(),Arrays.asList(time,point));
            copyAttributes(writer,output,data);
            for(Attribute attribute:source.getGlobalAttributes())if(!attribute.getDataType().isUnsigned())writer.addGroupAttribute(null,attribute);
            writer.addGroupAttribute(null,new Attribute("output_file_mode","separate"));
            writer.create();
            for(Variable coordinate:coordinates)writer.write(writer.findVariable(coordinate.getShortName()),coordinate.read());
            int points=sourcePoint.getLength();
            for(int t=0;t<sourceTime.getLength();t++){
                Array row=data.read(new int[]{t,0},new int[]{1,points});
                writer.write(output,new int[]{t,0},row);
            }
        }finally{writer.close();}
    }

    private static void copyAttributes(NetcdfFileWriter writer,Variable target,Variable source){
        for(Attribute attribute:source.getAttributes())if(!attribute.getDataType().isUnsigned())writer.addVariableAttribute(target,attribute);
    }
}
